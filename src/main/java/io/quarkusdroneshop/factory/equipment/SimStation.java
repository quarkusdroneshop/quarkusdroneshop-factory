package io.quarkusdroneshop.factory.equipment;

import io.quarkus.hibernate.orm.panache.PanacheEntityBase;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

@Entity
@Table(name = "sim_station")
public class SimStation extends PanacheEntityBase {
    @Id
    public String station;
    public String state;
    @Column(name = "error_code")
    public String errorCode;
}
