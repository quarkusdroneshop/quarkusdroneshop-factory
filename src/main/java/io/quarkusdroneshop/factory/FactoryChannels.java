package io.quarkusdroneshop.factory;

import io.quarkus.scheduler.Scheduled;
import io.quarkusdroneshop.factory.publish.Relay;
import io.smallrye.reactive.messaging.annotations.Blocking;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import org.apache.avro.Schema;
import org.apache.avro.generic.GenericRecord;
import org.eclipse.microprofile.reactive.messaging.Incoming;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;

/** 指示の受信と、定期処理。 */
@ApplicationScoped
public class FactoryChannels {

    @Inject
    FactoryEngine engine;

    @Inject
    Relay relay;

    @Incoming("factory-job")
    @Blocking
    public void workOrder(GenericRecord record) {
        Map<String, Object> order = new LinkedHashMap<>();
        for (Schema.Field field : record.getSchema().getFields()) {
            Object value = record.get(field.name());
            order.put(field.name(), value instanceof CharSequence text ? text.toString() : value);
        }
        engine.accept(order);
        relay.flush();
    }

    @Scheduled(every = "0.5s", concurrentExecution = Scheduled.ConcurrentExecution.SKIP)
    void tick() {
        engine.tick(Instant.now());
        relay.flush();
    }

    @Scheduled(every = "30s", delayed = "30s", concurrentExecution = Scheduled.ConcurrentExecution.SKIP)
    void heartbeat() {
        engine.heartbeat(Instant.now());
    }
}
