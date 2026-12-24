package io.quarkusdroneshop.factory.equipment;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import org.eclipse.microprofile.config.inject.ConfigProperty;
import tools.jackson.databind.ObjectMapper;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

/**
 * 模擬の設備。出庫、搬送、加工、仕分けの順に、各ステーションが同時に 1 件ずつ処理する。
 * virtual の指図は、別の模擬ラインで処理し、実機側の棚とステーションを使わない。
 */
@ApplicationScoped
public class SimulatedDriver implements EquipmentDriver {

    public static final List<String> STATIONS = List.of("HBW", "VGR", "MPO", "SLD");

    @Inject
    ObjectMapper mapper;

    @ConfigProperty(name = "factory.sim.seed")
    long seed;

    @ConfigProperty(name = "factory.sim.warehouse")
    List<String> warehouse;

    @ConfigProperty(name = "factory.sim.jitter")
    double jitter;

    @ConfigProperty(name = "factory.sim.hbw-ms")
    long hbwMs;

    @ConfigProperty(name = "factory.sim.vgr-ms")
    long vgrMs;

    @ConfigProperty(name = "factory.sim.sld-ms")
    long sldMs;

    /** 起動時に、棚とステーションがなければ作る。 */
    public void initialize() {
        if (SimSlot.count() == 0) {
            for (String entry : warehouse) {
                String[] parts = entry.split(":");
                SimSlot slot = new SimSlot();
                slot.slot = parts[0];
                slot.color = parts[1];
                slot.persist();
            }
        }
        for (String id : STATIONS) {
            if (SimStation.findById(id) == null) {
                SimStation station = new SimStation();
                station.station = id;
                station.state = "IDLE";
                station.persist();
            }
        }
    }

    @Override
    public void start(Map<String, Object> job) {
        SimJob sim = new SimJob();
        sim.job = (String) job.get("job");
        sim.payload = mapper.writeValueAsString(job);
        sim.seq = SimJob.count() + 1;
        sim.prio = ((Number) job.get("prio")).intValue();
        sim.virtualLine = (Boolean) job.get("virtual");
        sim.persist();
    }

    @Override
    public List<Map<String, Object>> events(Instant now) {
        List<Map<String, Object>> events = new ArrayList<>();
        finish(now, events);
        for (boolean virtualLine : new boolean[] {false, true}) {
            for (int step = 0; step < STATIONS.size(); step++) {
                begin(virtualLine, step, now, events);
            }
        }
        return events;
    }

    private void finish(Instant now, List<Map<String, Object>> events) {
        List<SimJob> due = SimJob.list("running = true and endsAt <= ?1 order by seq", now);
        for (SimJob job : due) {
            String station = STATIONS.get(job.step);
            boolean failed = !job.virtualLine && takeFault("STATION_FAILURE", station) != null;
            Map<String, Object> event = progress(job, station, failed ? "FAIL" : "END", now);
            if ("SLD".equals(station) && !failed) {
                String color = (String) payload(job).get("slot_color");
                // 色違いは、仕分けの検出値を変えて起こす
                event.put("color", !job.virtualLine && takeFault("WRONG_COLOR", null) != null ? "B" : color);
            }
            // 在庫の公開は出庫の完了時。受け側は同じ時点で引き当てを解くので、二重に数えない。
            // 進捗より先に送り、数え方が一時的にずれても、少ない側にする
            if ("HBW".equals(station) && job.slot != null) {
                events.add(stockEvent(SimSlot.findById(job.slot), now));
            }
            events.add(event);
            job.running = false;
            job.step++;
            job.done = failed || job.step == STATIONS.size();
            if (!job.virtualLine) {
                setStation(station, failed ? "ERROR" : "IDLE", failed ? "STATION_FAILURE" : null, now, events);
            }
        }
    }

    private void begin(boolean virtualLine, int step, Instant now, List<Map<String, Object>> events) {
        if (SimJob.count("running = true and virtualLine = ?1 and step = ?2", virtualLine, step) > 0) {
            return;
        }
        SimJob job = SimJob.find("done = false and running = false and virtualLine = ?1 and step = ?2 "
                + "order by prio desc, seq", virtualLine, step).firstResult();
        if (job == null) {
            return;
        }
        String station = STATIONS.get(step);
        events.add(progress(job, station, "START", now));
        if (!virtualLine) {
            setStation(station, "BUSY", null, now, events);
            if (step == 0 && !retrieve(job)) {
                events.add(progress(job, station, "FAIL", now));
                job.done = true;
                setStation(station, "ERROR", "OUT_OF_STOCK", now, events);
                return;
            }
        }
        job.running = true;
        job.endsAt = now.plusMillis(duration(job));
    }

    private boolean retrieve(SimJob job) {
        String color = (String) payload(job).get("slot_color");
        SimSlot slot = SimSlot.find("color = ?1 order by slot", color).firstResult();
        if (slot == null) {
            return false;
        }
        slot.color = null;
        job.slot = slot.slot;
        return true;
    }

    /** 同じ指図と工程は、いつも同じ所要時間になる。 */
    private long duration(SimJob job) {
        long base = switch (job.step) {
            case 0 -> hbwMs;
            case 1 -> vgrMs;
            case 2 -> ((Number) payload(job).get("mpo_ms")).longValue();
            default -> sldMs;
        };
        double random = new Random(seed * 31 + (job.job + "|" + job.step).hashCode()).nextDouble();
        return Math.round(base * (1 + jitter * (2 * random - 1)));
    }

    @Override
    public List<Map<String, Object>> status(Instant now) {
        List<SimStation> stations = SimStation.list("order by station");
        return stations.stream().map(s -> statusEvent(s, now)).toList();
    }

    @Override
    public List<Map<String, Object>> stock(Instant now) {
        List<SimSlot> slots = SimSlot.list("order by slot");
        return slots.stream().map(s -> stockEvent(s, now)).toList();
    }

    @Override
    public void reset() {
        SimJob.deleteAll();
        SimSlot.deleteAll();
        SimStation.deleteAll();
        SimFault.deleteAll();
        SimJob.getEntityManager().flush();
        SimJob.getEntityManager().clear();
        initialize();
    }

    public void reserveFault(String name, String arg) {
        SimFault fault = SimFault.findById(name);
        if (fault == null) {
            fault = new SimFault();
            fault.name = name;
            fault.persist();
        }
        fault.arg = arg;
    }

    private SimFault takeFault(String name, String station) {
        SimFault fault = SimFault.findById(name);
        if (fault == null || (station != null && !station.equals(fault.arg))) {
            return null;
        }
        fault.delete();
        return fault;
    }

    private void setStation(String id, String state, String error, Instant now, List<Map<String, Object>> events) {
        SimStation station = SimStation.findById(id);
        station.state = state;
        station.errorCode = error;
        events.add(statusEvent(station, now));
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> payload(SimJob job) {
        return mapper.readValue(job.payload, Map.class);
    }

    private static Map<String, Object> progress(SimJob job, String station, String event, Instant now) {
        Map<String, Object> map = event("progress", now);
        map.put("job", job.job);
        map.put("station", station);
        map.put("event", event);
        map.put("virtual", job.virtualLine);
        return map;
    }

    private static Map<String, Object> statusEvent(SimStation station, Instant now) {
        Map<String, Object> map = event("equipment", now);
        map.put("station", station.station);
        map.put("state", station.state);
        map.put("error", station.errorCode);
        return map;
    }

    private static Map<String, Object> stockEvent(SimSlot slot, Instant now) {
        Map<String, Object> map = event("stock", now);
        map.put("slot", slot.slot);
        map.put("color", slot.color);
        return map;
    }

    private static Map<String, Object> event(String kind, Instant now) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("kind", kind);
        map.put("ts", now.toEpochMilli());
        return map;
    }
}
