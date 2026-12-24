package io.quarkusdroneshop.factory.equipment;

import io.quarkus.hibernate.orm.panache.PanacheEntityBase;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** 次の 1 回だけ起こす失敗の予約。name は WRONG_COLOR か STATION_FAILURE。 */
@Entity
@Table(name = "sim_fault")
public class SimFault extends PanacheEntityBase {
    @Id
    public String name;
    public String arg;
}
