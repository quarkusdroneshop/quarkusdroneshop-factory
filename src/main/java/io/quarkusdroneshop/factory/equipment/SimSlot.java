package io.quarkusdroneshop.factory.equipment;

import io.quarkus.hibernate.orm.panache.PanacheEntityBase;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

@Entity
@Table(name = "sim_slot")
public class SimSlot extends PanacheEntityBase {
    @Id
    public String slot;
    public String color;
}
