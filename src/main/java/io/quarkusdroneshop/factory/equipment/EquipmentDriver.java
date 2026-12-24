package io.quarkusdroneshop.factory.equipment;

import java.time.Instant;
import java.util.List;
import java.util.Map;

/**
 * 設備との境界。受け渡すのは設備の形式だけで、注文の番号は渡さない。
 * 呼び出し側のトランザクションの中で使う。
 *
 * イベントは kind で区別する。
 * progress: job, station, event(START/END/FAIL), ts, color?, virtual
 * equipment: station, state(IDLE/BUSY/ERROR), error?, ts
 * stock: slot, color?, ts
 */
public interface EquipmentDriver {

    void start(Map<String, Object> job);

    /** now までに起きたことを返す。 */
    List<Map<String, Object>> events(Instant now);

    /** 全ステーションの状態 (定期の通知用)。 */
    List<Map<String, Object>> status(Instant now);

    /** 全棚の在庫。 */
    List<Map<String, Object>> stock(Instant now);

    void reset();
}
