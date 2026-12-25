package io.quarkusdroneshop.factory.converter;

import jakarta.annotation.PostConstruct;
import jakarta.enterprise.context.ApplicationScoped;
import org.eclipse.microprofile.config.inject.ConfigProperty;
import tools.jackson.databind.JsonNode;
import tools.jackson.dataformat.yaml.YAMLMapper;

import java.io.IOException;
import java.io.InputStream;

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

    /** 設備の語 (工程、状態、色) を共通形式の語にする。 */
    public String toCommon(String table, Object deviceValue) {
        JsonNode mapped = rules.get(table).get(String.valueOf(deviceValue));
        if (mapped == null) {
            throw new IllegalStateException("対応しない設備の値です: " + table + "=" + deviceValue);
        }
        return mapped.asString();
    }
}
