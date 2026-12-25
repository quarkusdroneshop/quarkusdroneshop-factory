package io.quarkusdroneshop.factory;

import io.quarkus.narayana.jta.QuarkusTransaction;
import io.quarkus.runtime.StartupEvent;
import io.quarkusdroneshop.factory.converter.Converter;
import io.quarkusdroneshop.factory.converter.Rejection;
import io.quarkusdroneshop.factory.equipment.SimulatedDriver;
import io.quarkusdroneshop.factory.order.Job;
import io.quarkusdroneshop.factory.publish.Publisher;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.event.Observes;
import jakarta.inject.Inject;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 指図の受付と、設備の出来事の発行。
 * 受信、定期処理、管理 API は、1 件ずつ順に処理する (レプリカは 1)。
 * 各メソッドは 1 つのトランザクションで、状態の更新と送信予定を一緒に確定する。
 */
@ApplicationScoped
public class FactoryEngine {

    @Inject
    Converter converter;

    @Inject
    SimulatedDriver driver;

    @Inject
    Publisher publisher;

    void onStart(@Observes StartupEvent event) {
        QuarkusTransaction.requiringNew().run(() -> {
            driver.initialize();
            publish(driver.stock(Instant.now()));
            publish(driver.status(Instant.now()));
        });
    }

    /** 製造指示を受け付ける。同じ workOrderId は実行せず、同じ応答を返す。 */
    public synchronized void accept(Map<String, Object> order) {
        QuarkusTransaction.requiringNew().run(() -> {
            String workOrderId = required(order, "workOrderId");
            Job job = Job.findById(workOrderId);
            if (job == null) {
                job = new Job();
                job.workOrderId = workOrderId;
                job.orderId = required(order, "orderId");
                job.lineItemId = required(order, "lineItemId");
                job.ruleVersion = converter.version();
                try {
                    driver.start(converter.toDevice(order));
                    job.result = "ACCEPTED";
                } catch (Rejection rejection) {
                    job.result = "REJECTED";
                    job.reason = rejection.reason;
                    Map<String, Object> quarantine = new LinkedHashMap<>();
                    quarantine.put("reason", rejection.reason);
                    quarantine.put("detail", rejection.getMessage());
                    quarantine.put("ruleVersion", job.ruleVersion);
                    quarantine.put("workOrder", order);
                    publisher.json("request-work-order-quarantine", workOrderId, quarantine);
                }
                job.persist();
            }
            Map<String, Object> reply = new LinkedHashMap<>();
            reply.put("workOrderId", workOrderId);
            reply.put("result", job.result);
            reply.put("reason", job.reason);
            publisher.avro("response-work-order", workOrderId,
                    "response-wo|" + workOrderId + "|" + job.result, reply);
        });
    }

    public synchronized void tick(Instant now) {
        QuarkusTransaction.requiringNew().run(() -> publish(driver.events(now)));
    }

    public synchronized void heartbeat(Instant now) {
        QuarkusTransaction.requiringNew().run(() -> publish(driver.status(now)));
    }

    /** 在庫と指図を初期化する。 */
    public synchronized void reset() {
        QuarkusTransaction.requiringNew().run(() -> {
            driver.reset();
            Job.deleteAll();
            publish(driver.stock(Instant.now()));
            publish(driver.status(Instant.now()));
        });
    }

    public synchronized void reserveFault(String name, String arg) {
        QuarkusTransaction.requiringNew().run(() -> driver.reserveFault(name, arg));
    }

    public synchronized Map<String, Object> state() {
        return QuarkusTransaction.requiringNew().call(() -> {
            Map<String, Object> state = new LinkedHashMap<>();
            state.put("ruleVersion", converter.version());
            state.put("stations", driver.status(Instant.now()));
            state.put("stock", driver.stock(Instant.now()));
            state.put("jobs", Job.<Job>listAll().stream().map(j -> Map.of(
                    "workOrderId", j.workOrderId, "result", j.result)).toList());
            return state;
        });
    }

    /** 設備の出来事を、共通形式にして送信予定に積む。 */
    private void publish(List<Map<String, Object>> events) {
        for (Map<String, Object> event : events) {
            long ts = (Long) event.get("ts");
            Map<String, Object> message = new LinkedHashMap<>();
            switch ((String) event.get("kind")) {
                case "progress" -> {
                    Job job = Job.findById((String) event.get("job"));
                    String process = converter.toCommon("process", event.get("station"));
                    String phase = converter.toCommon("phase", event.get("event"));
                    message.put("workOrderId", job.workOrderId);
                    message.put("orderId", job.orderId);
                    message.put("lineItemId", job.lineItemId);
                    message.put("process", process);
                    message.put("phase", phase);
                    message.put("occurredAt", ts);
                    message.put("detectedColor", event.get("color") == null ? null
                            : converter.toCommon("color", event.get("color")));
                    message.put("simulated", event.get("virtual"));
                    publisher.avro("dataproduct-process-progress", job.workOrderId,
                            "progress|" + job.workOrderId + "|" + process + "|" + phase, message);
                }
                case "equipment" -> {
                    String id = (String) event.get("station");
                    message.put("equipmentId", id);
                    message.put("state", event.get("state"));
                    message.put("errorCode", event.get("error"));
                    message.put("occurredAt", ts);
                    publisher.avro("dataproduct-equipment-status", id,
                            "equipment|" + id + "|" + event.get("state") + "|" + ts, message);
                }
                case "stock" -> {
                    String slot = (String) event.get("slot");
                    message.put("slot", slot);
                    message.put("color", event.get("color") == null ? null
                            : converter.toCommon("color", event.get("color")));
                    message.put("updatedAt", ts);
                    publisher.avro("dataproduct-warehouse-stock", slot, "stock|" + slot + "|" + ts, message);
                }
                default -> throw new IllegalStateException("不明な出来事: " + event);
            }
        }
    }

    /** 指図を特定する項目がないと応答も返せないので、例外にして DLQ に退避する。 */
    private static String required(Map<String, Object> order, String field) {
        Object value = order.get(field);
        if (value == null || value.toString().isBlank()) {
            throw new IllegalArgumentException("必須の項目がありません: " + field);
        }
        return value.toString();
    }
}
