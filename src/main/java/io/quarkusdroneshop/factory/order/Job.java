package io.quarkusdroneshop.factory.order;

import io.quarkus.hibernate.orm.panache.PanacheEntityBase;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** 受け付けた指図。注文の番号はここにだけ持ち、設備には渡さない。 */
@Entity
@Table(name = "jobs")
public class Job extends PanacheEntityBase {
    @Id
    @Column(name = "work_order_id")
    public String workOrderId;
    @Column(name = "order_id")
    public String orderId;
    @Column(name = "line_item_id")
    public String lineItemId;
    public String result;
    public String reason;
    @Column(name = "rule_version")
    public String ruleVersion;
}
