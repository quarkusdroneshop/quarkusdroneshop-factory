package io.quarkusdroneshop.factory.equipment;

import io.quarkus.hibernate.orm.panache.PanacheEntityBase;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;

@Entity
@Table(name = "sim_job")
public class SimJob extends PanacheEntityBase {
    @Id
    public String job;
    public String payload;
    public long seq;
    public int prio;
    @Column(name = "virtual_line")
    public boolean virtualLine;
    /** 次に行う、または実行中の工程 (0..3) */
    public int step;
    public boolean running;
    @Column(name = "ends_at")
    public Instant endsAt;
    public boolean done;
    /** 出庫元の棚。出庫が終わった時点で、空になったことを公開する */
    public String slot;
}
