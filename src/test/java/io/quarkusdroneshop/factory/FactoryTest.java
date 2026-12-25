package io.quarkusdroneshop.factory;

import org.junit.jupiter.api.AfterEach;
import io.quarkus.narayana.jta.QuarkusTransaction;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.QuarkusTestProfile;
import io.quarkus.test.junit.TestProfile;
import io.quarkusdroneshop.factory.publish.Outbox;
import io.quarkusdroneshop.factory.publish.Relay;
import io.smallrye.reactive.messaging.kafka.api.OutgoingKafkaRecordMetadata;
import io.smallrye.reactive.messaging.memory.TestOutgoing;
import io.smallrye.reactive.messaging.memory.TestingConnector;
import jakarta.inject.Inject;
import org.apache.avro.Schema;
import org.apache.avro.generic.GenericData;
import org.apache.avro.generic.GenericRecord;
import org.eclipse.microprofile.reactive.messaging.spi.Connector;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static io.restassured.RestAssured.given;
import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.*;

@QuarkusTest
@TestProfile(FactoryTest.Profile.class)
public class FactoryTest {

    public static class Profile implements QuarkusTestProfile {
        @Override
        public Map<String, String> getConfigOverrides() {
            Map<String, String> config = new HashMap<>();
            config.put("factory.admin-token", "test-token");
            config.putAll(TestingConnector.switchIncomingChannelsToTesting("work-order"));
            config.putAll(TestingConnector.switchOutgoingChannelsToTesting("factory-json", "factory-avro"));
            return config;
        }
    }

    static final String PROGRESS = "dataproduct-process-progress";

    @Inject
    FactoryEngine engine;

    @Inject
    Relay relay;

    @Inject
    @Connector("smallrye-testing")
    TestingConnector connector;

    Instant now = Instant.parse("2026-12-24T00:00:00Z");

    @BeforeEach
    void clean() {
        engine.reset();
        relay.flush();
        avro().clear();
        json().clear();
    }

    @Test
    void acceptedOrderRunsFourProcessesInOrder() {
        engine.accept(order("WO-1", "WHITE", false));
        run();

        assertEquals("ACCEPTED", replies().get(0).get("result").toString());
        assertEquals(List.of("RETRIEVE_STARTED", "RETRIEVE_COMPLETED", "TRANSPORT_STARTED", "TRANSPORT_COMPLETED",
                "PROCESS_STARTED", "PROCESS_COMPLETED", "SORT_STARTED", "SORT_COMPLETED"), steps("WO-1"));
        GenericRecord last = progress("WO-1").get(7);
        assertEquals("WHITE", last.get("detectedColor").toString());
        assertEquals("order-WO-1", last.get("orderId").toString());
        // 番号の小さい白の棚が空になる
        GenericRecord stock = sent("dataproduct-warehouse-stock").get(0);
        assertEquals("A1", stock.get("slot").toString());
        assertNull(stock.get("color"));
        assertFalse(sent("dataproduct-equipment-status").isEmpty());
    }

    @Test
    void sameWorkOrderIsNotExecutedTwice() {
        engine.accept(order("WO-1", "WHITE", false));
        engine.accept(order("WO-1", "WHITE", false));
        run();

        assertEquals(2, replies().size());
        assertEquals(replies().get(0).get("eventId"), replies().get(1).get("eventId"));
        assertEquals(8, progress("WO-1").size());
    }

    @Test
    void unconvertibleOrderIsQuarantinedAndRejected() {
        engine.accept(order("WO-1", "GREEN", false));
        Map<String, Object> tooLong = order("WO-2", "WHITE", false);
        tooLong.put("extraSeconds", 9999);
        engine.accept(tooLong);
        Map<String, Object> missing = order("WO-3", "WHITE", false);
        missing.remove("color");
        engine.accept(missing);
        run();

        assertEquals(List.of("RANGE", "RANGE", "FORMAT"),
                replies().stream().map(r -> r.get("reason").toString()).toList());
        assertEquals(3, json().sent().size());
        assertTrue(sent(PROGRESS).isEmpty());
    }

    @Test
    void emptyShelfFailsRetrieval() {
        for (int i = 1; i <= 4; i++) {
            engine.accept(order("WO-" + i, "RED", false));
        }
        run();

        assertEquals(List.of("RETRIEVE_STARTED", "RETRIEVE_FAILED"), steps("WO-4"));
        assertEquals(8, progress("WO-3").size());
    }

    @Test
    void expressGoesFirstAndVirtualLineRunsSeparately() {
        engine.accept(order("WO-1", "WHITE", false));
        Map<String, Object> express = order("WO-2", "WHITE", false);
        express.put("deliveryOption", "EXPRESS");
        engine.accept(express);
        engine.accept(order("WO-V", "WHITE", true));
        engine.tick(now);
        relay.flush();

        assertEquals(List.of("RETRIEVE_STARTED"), steps("WO-2"));
        assertTrue(steps("WO-1").isEmpty());
        assertEquals(List.of("RETRIEVE_STARTED"), steps("WO-V"));
        assertEquals(true, progress("WO-V").get(0).get("simulated"));
        // 在庫は出庫が終わるまで公開しない。模擬ラインは実機の棚を使わない
        assertTrue(sent("dataproduct-warehouse-stock").isEmpty());
        engine.tick(now.plusSeconds(10));
        relay.flush();
        assertEquals(1, sent("dataproduct-warehouse-stock").size());
    }

    @Test
    void reservedFaultsAreAppliedOnce() {
        given().header("X-Admin-Token", "test-token").contentType("application/json")
                .body("{\"wrongColorNext\": true, \"stationFailureNext\": \"MPO\"}")
                .post("/sim/faults").then().statusCode(204);
        engine.accept(order("WO-1", "WHITE", false));
        engine.accept(order("WO-2", "WHITE", false));
        run();

        assertEquals("PROCESS_FAILED", steps("WO-1").get(5));
        assertEquals(6, steps("WO-1").size());
        assertEquals("BLUE", progress("WO-2").get(7).get("detectedColor").toString());
    }

    @Test
    void adminApiNeedsTheToken() {
        given().get("/sim/state").then().statusCode(401);
        given().header("X-Admin-Token", "wrong").post("/sim/reset").then().statusCode(401);
        given().header("X-Admin-Token", "test-token").get("/sim/state").then().statusCode(200);
    }

    @Test
    void messagesStayInOutboxUntilSentAndArriveThroughTheChannel() throws IOException {
        GenericData.Record record = new GenericData.Record(new Schema.Parser().parse(
                Thread.currentThread().getContextClassLoader().getResourceAsStream("avro/request-work-order.avsc")));
        order("WO-1", "WHITE", false).forEach(record::put);
        record.put("eventId", "e1");
        record.put("planVersion", 1L);
        connector.source("work-order").deliver(record);
        await().until(() -> !replies().isEmpty());

        engine.tick(now);
        assertTrue(unsent() > 0);
        relay.flush();
        assertEquals(0, unsent());
        assertEquals(List.of("RETRIEVE_STARTED"), steps("WO-1"));
    }

    /** 時刻を進めて、全工程を終わらせる。 */
    private void run() {
        for (int i = 0; i < 80; i++) {
            now = now.plusSeconds(10);
            engine.tick(now);
        }
        relay.flush();
    }

    private static Map<String, Object> order(String id, String color, boolean simulated) {
        Map<String, Object> order = new HashMap<>();
        order.put("workOrderId", id);
        order.put("orderId", "order-" + id);
        order.put("lineItemId", "line-" + id);
        order.put("color", color);
        order.put("attempt", 1);
        order.put("deliveryOption", "NORMAL");
        order.put("extraSeconds", 0);
        order.put("simulated", simulated);
        return order;
    }

    private long unsent() {
        return QuarkusTransaction.requiringNew().call(() -> Outbox.count("sent = false"));
    }

    private TestOutgoing<Object> avro() {
        return connector.sink("factory-avro");
    }

    private TestOutgoing<Object> json() {
        return connector.sink("factory-json");
    }

    private List<GenericRecord> sent(String topic) {
        return avro().sent().stream()
                .filter(m -> m.getMetadata(OutgoingKafkaRecordMetadata.class).orElseThrow().getTopic().equals(topic))
                .map(m -> (GenericRecord) m.getPayload())
                .toList();
    }

    private List<GenericRecord> replies() {
        return sent("response-work-order");
    }

    private List<GenericRecord> progress(String workOrderId) {
        return sent(PROGRESS).stream().filter(r -> r.get("workOrderId").toString().equals(workOrderId)).toList();
    }

    private List<String> steps(String workOrderId) {
        return progress(workOrderId).stream().map(r -> r.get("process") + "_" + r.get("phase")).toList();
    }

    // ---- データ契約の品質条件 (request.md「データ契約」)。どのテストで出たメッセージも、満たすこと ----

    @AfterEach
    void publishedDataMeetsTheContract() {
        relay.flush();
        for (GenericRecord r : sent(PROGRESS)) {
            assertPresent(r, "workOrderId");
            assertTrue(List.of("STARTED", "COMPLETED", "FAILED").contains(r.get("phase").toString()), r.toString());
        }
        sent("dataproduct-equipment-status").forEach(r -> assertPresent(r, "equipmentId"));
        sent("dataproduct-warehouse-stock").forEach(r -> assertPresent(r, "slot"));
    }

    @Test
    void everyDataProductIsPublishedForTheContractCheck() {
        engine.accept(order("WO-1", "WHITE", false));
        run();
        for (String topic : List.of(PROGRESS, "dataproduct-equipment-status", "dataproduct-warehouse-stock")) {
            assertFalse(sent(topic).isEmpty(), topic);
        }
    }

    private static void assertPresent(GenericRecord record, String key) {
        assertTrue(record.get(key) != null && !record.get(key).toString().isBlank(), record.toString());
    }
}
