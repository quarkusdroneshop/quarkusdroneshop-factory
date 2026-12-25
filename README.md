# quarkusdroneshop-factory (模擬工場)

製造指示を受けて、出庫、搬送、加工、仕分けの 4 工程を模擬し、結果をデータプロダクトとして発行します。
模擬なのは設備だけで、`EquipmentDriver` を差し替えると実機につながります。

| 向き | トピック |
| --- | --- |
| 受信 | `request-work-order` (読めないメッセージは `request-work-order.dlq`) |
| 送信 | `response-work-order`、`request-work-order-quarantine`、`dataproduct-process-progress`、`dataproduct-equipment-status`、`dataproduct-warehouse-stock` |

- スキーマは `src/main/resources/avro/`。アプリは登録しません。先に Apicurio に登録してください。
- 変換のルールは `src/main/resources/rules/`。`FACTORY_RULES_VERSION` で版を選びます。
- 指図と在庫は H2 のファイル (`FACTORY_DATA_DIR`) に保存します。レプリカは 1 です。
- 管理 API: `GET /sim/state`、`POST /sim/reset`、`POST /sim/faults`。`X-Admin-Token` ヘッダーが `FACTORY_ADMIN_TOKEN` と一致する必要があります。
- 模擬の製造ライン (`simulated=true`) は、在庫の制限がありません。

```bash
./mvnw test
```

```bash
./mvnw quarkus:dev
```
