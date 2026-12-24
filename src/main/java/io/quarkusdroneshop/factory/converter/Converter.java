package io.quarkusdroneshop.factory.converter;

import jakarta.annotation.PostConstruct;
import jakarta.enterprise.context.ApplicationScoped;
import org.eclipse.microprofile.config.inject.ConfigProperty;
import tools.jackson.databind.JsonNode;
import tools.jackson.dataformat.yaml.YAMLMapper;

import java.io.IOException;
import java.io.InputStream;
import java.util.LinkedHashMap;
import java.util.Map;

/** 版のあるルールで、共通形式と設備の形式を変換する。 */
@ApplicationScoped
public class Converter {

    @ConfigProperty(name = "factory.rules.version")
    String version;

    private JsonNode rules;

    @PostConstruct
    void load() {
        String path = "rules/work-order-" + version + ".yaml";
        try (InputStream in = Thread.currentThread().getContextClassLoader().getResourceAsStream(path)) {
            if (in == null) {
                throw new IllegalStateException("ルールがありません: " + path);
            }
            rules = YAMLMapper.builder().build().readTree(in);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
        if (!rules.path("approved").asBoolean(false)) {
            throw new IllegalStateException("未承認のルールです: " + path);
        }
    }

    public String version() {
        return version;
    }

    /** 共通形式の指図を、設備の形式にする。 */
    public Map<String, Object> toDevice(Map<String, Object> order) {
        Map<String, Object> job = new LinkedHashMap<>();
        for (Map.Entry<String, JsonNode> field : rules.get("job").properties()) {
            JsonNode rule = field.getValue();
            String from = rule.get("from").asString();
            Object value = order.get(from);
            if (value == null || value.toString().isBlank()) {
                throw new Rejection("FORMAT", "必須の項目がありません: " + from);
            }
            if (rule.has("values")) {
                JsonNode mapped = rule.get("values").get(value.toString());
                if (mapped == null) {
                    throw new Rejection("RANGE", "対応しない値です: " + from + "=" + value);
                }
                value = mapped.isNumber() ? (Object) mapped.asInt() : mapped.asString();
            } else if (rule.has("min")) {
                if (!(value instanceof Number number)) {
                    throw new Rejection("FORMAT", "数値ではありません: " + from);
                }
                long converted = number.longValue() * rule.path("factor").asLong(1) + rule.path("base").asLong(0);
                if (converted < rule.get("min").asLong() || converted > rule.get("max").asLong()) {
                    throw new Rejection("RANGE", "範囲外です: " + from + "=" + value);
                }
                value = converted;
            }
            job.put(field.getKey(), value);
        }
        return job;
    }

    /** 設備の語 (工程、状態、色) を共通形式の語にする。 */
    public String toCommon(String table, Object deviceValue) {
        JsonNode mapped = rules.get(table).get(String.valueOf(deviceValue));
        if (mapped == null) {
            throw new IllegalStateException("対応しない設備の値です: " + table + "=" + deviceValue);
        }
        return mapped.asString();
    }
}
