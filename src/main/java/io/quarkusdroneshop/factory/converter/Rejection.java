package io.quarkusdroneshop.factory.converter;

/** 変換できない指図。推測で埋めず、隔離して拒否を返す。reason は FORMAT か RANGE。 */
public class Rejection extends RuntimeException {

    public final String reason;

    public Rejection(String reason, String message) {
        super(message);
        this.reason = reason;
    }
}
