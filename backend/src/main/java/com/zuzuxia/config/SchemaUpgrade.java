package com.zuzuxia.config;

import com.zuzuxia.mapper.Database;
import com.zuzuxia.service.AddressService;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.List;
import java.util.Map;

/**
 * 轻量结构升级：为物品补充地图取件点所需的字段。
 * 演示库是既有的，不重建库，只在缺列时补上。
 */
@Configuration
public class SchemaUpgrade {

    @Bean
    public ApplicationRunner itemLocationColumns(Database db) {
        return args -> {
            addColumnIfMissing(db, "latitude", "DECIMAL(10,7) DEFAULT NULL COMMENT '取件点纬度（GCJ-02）'");
            addColumnIfMissing(db, "longitude", "DECIMAL(10,7) DEFAULT NULL COMMENT '取件点经度（GCJ-02）'");
            addColumnIfMissing(db, "city", "VARCHAR(50) DEFAULT NULL COMMENT '所属城市（用于同城过滤）'");
            addColumnIfMissing(db, "address", "VARCHAR(200) DEFAULT NULL COMMENT '取件点详细地址'");
            addColumnIfMissing(db, "audit_reason", "VARCHAR(255) DEFAULT NULL COMMENT '物品审核驳回理由'");
            addColumnIfMissing(db, "audited_at", "DATETIME DEFAULT NULL COMMENT '物品审核时间'");
            addColumnIfMissing(db, "rental_mode", "VARCHAR(20) NOT NULL DEFAULT 'LONG_TERM' COMMENT '租赁模式：LONG_TERM 长期租赁 / ONE_TIME 一次租赁'");
            addColumnIfMissing(db, "all_time_rentable", "TINYINT NOT NULL DEFAULT 0 COMMENT '是否全时段可租：1 全时段可租 / 0 指定可租时段'");
            addColumnIfMissing(db, "orders", "delivery_receiver", "VARCHAR(50) DEFAULT NULL COMMENT '取件联系人姓名'");
            addColumnIfMissing(db, "orders", "delivery_phone", "VARCHAR(20) DEFAULT NULL COMMENT '取件联系电话'");
            addColumnIfMissing(db, "orders", "delivery_region", "VARCHAR(100) DEFAULT NULL COMMENT '取货所在地区'");
            addColumnIfMissing(db, "orders", "delivery_address", "VARCHAR(255) DEFAULT NULL COMMENT '取货详细地址（出租方默认地址）'");
            addColumnIfMissing(db, "orders", "delivery_postal_code", "VARCHAR(10) DEFAULT NULL COMMENT '取货邮编'");
            addColumnIfMissing(db, "orders", "delivered_at", "DATETIME DEFAULT NULL COMMENT '出租人确认已送达时间'");
            addColumnIfMissing(db, "orders", "actual_start_date", "DATE DEFAULT NULL COMMENT '实际起租日期（逾期交货顺延）'");
            addColumnIfMissing(db, "orders", "delivery_overdue_days", "INT NOT NULL DEFAULT 0 COMMENT '出租人逾期交货天数'");
            addColumnIfMissing(db, "orders", "delivery_overdue_refund", "DECIMAL(10,2) NOT NULL DEFAULT 0.00 COMMENT '出租人逾期交货应退租用人费用'");
            addColumnIfMissing(db, "orders", "delivery_warned_at", "DATETIME DEFAULT NULL COMMENT '平台发出逾期交货警告时间'");
            addColumnIfMissing(db, "orders", "return_overdue_days", "INT NOT NULL DEFAULT 0 COMMENT '租用人逾期归还天数'");
            addColumnIfMissing(db, "orders", "return_overdue_fee", "DECIMAL(10,2) NOT NULL DEFAULT 0.00 COMMENT '租用人逾期归还追加费用'");
            addColumnIfMissing(db, "orders", "return_warned_at", "DATETIME DEFAULT NULL COMMENT '平台发出逾期归还警告时间'");
            // 若旧库存在已移除的 SHIPPED 状态，平滑迁移为 RENTING
            try {
                db.update("update orders set status='RENTING' where status='SHIPPED'");
            } catch (RuntimeException e) {
                System.err.println("[schema] 跳过 orders.SHIPPED 迁移：" + e.getMessage());
            }
            // 禁止自租约束（若旧库已存在非法自租记录，先标记取消再加约束）
            try {
                Long hasChk = db.count(
                        "select count(*) from information_schema.table_constraints where table_schema = database() and table_name = 'orders' and constraint_name = 'chk_orders_not_self'");
                if (hasChk == null || hasChk == 0) {
                    db.update("delete from orders where owner_id = renter_id");
                    db.update("alter table orders add constraint chk_orders_not_self check (owner_id <> renter_id)");
                }
            } catch (RuntimeException e) {
                System.err.println("[schema] 跳过 orders.chk_orders_not_self：" + e.getMessage());
            }
        };
    }

    /** 常用取件地址：用户存过的地点，发布时可直接选 */
    @Bean
    public ApplicationRunner userAddressTable(Database db) {
        return args -> {
            try {
                db.update("create table if not exists user_address (" +
                        "id bigint primary key auto_increment," +
                        "user_id bigint not null," +
                        "label varchar(32) default null," +
                        "address varchar(200) not null," +
                        "location varchar(100) default null," +
                        "latitude decimal(10,7) default null," +
                        "longitude decimal(10,7) default null," +
                        "receiver_name varchar(50) default null," +
                        "receiver_phone varchar(20) default null," +
                        "region varchar(100) default null," +
                        "postal_code varchar(10) default null," +
                        "is_default tinyint not null default 0," +
                        "is_top tinyint not null default 0," +
                        "created_at datetime default current_timestamp," +
                        "key idx_user (user_id)) engine=InnoDB default charset=utf8mb4");
            } catch (RuntimeException e) {
                System.err.println("[schema] 跳过 user_address：" + e.getMessage());
            }
            // 旧演示库升级：地址簿补收件人与默认标记
            addColumnIfMissing(db, "user_address", "receiver_name", "VARCHAR(50) DEFAULT NULL COMMENT '收件人姓名'");
            addColumnIfMissing(db, "user_address", "receiver_phone", "VARCHAR(20) DEFAULT NULL COMMENT '收件人电话'");
            addColumnIfMissing(db, "user_address", "region", "VARCHAR(100) DEFAULT NULL COMMENT '所在地区'");
            addColumnIfMissing(db, "user_address", "postal_code", "VARCHAR(10) DEFAULT NULL COMMENT '邮编'");
            addColumnIfMissing(db, "user_address", "is_default", "TINYINT NOT NULL DEFAULT 0 COMMENT '是否默认地址'");
            addColumnIfMissing(db, "user_address", "is_top", "TINYINT NOT NULL DEFAULT 0 COMMENT '是否置顶'");
            addColumnIfMissing(db, "item", "city", "VARCHAR(50) DEFAULT NULL COMMENT '所属城市（用于同城过滤）'");
            backfillItemCities(db);
            enforceUserPhoneNotNull(db);
            dropLegacyItemDeliveryType(db);
        };
    }

    /** 同步 user.phone 为 NOT NULL（手机号必填） */
    private void enforceUserPhoneNotNull(Database db) {
        try {
            Long nullable = db.count(
                    "select count(*) from information_schema.columns where table_schema = database() and table_name = 'user' and column_name = 'phone' and is_nullable = 'YES'");
            if (nullable != null && nullable > 0) {
                db.update("update user set phone='' where phone is null");
                db.update("alter table user modify column phone varchar(20) not null comment '手机号（必填）'");
            }
        } catch (RuntimeException e) {
            System.err.println("[schema] 跳过 user.phone 非空约束：" + e.getMessage());
        }
    }

    /** 清理已废弃的跨城/快递字段 item.delivery_type（平台已统一仅限同城） */
    private void dropLegacyItemDeliveryType(Database db) {
        try {
            Long exists = db.count(
                    "select count(*) from information_schema.columns where table_schema = database() and table_name = 'item' and column_name = 'delivery_type'");
            if (exists != null && exists > 0) {
                db.update("alter table item drop column delivery_type");
            }
        } catch (RuntimeException e) {
            System.err.println("[schema] 跳过清理 item.delivery_type：" + e.getMessage());
        }
    }

    /** 为历史物品补全 city 字段（优先出租方默认地址，其次物品 address/location，兜底默认城市） */
    private void backfillItemCities(Database db) {
        try {
            List<Map<String, Object>> missing = db.rows(
                    "select id, owner_id, address, location from item where city is null or city = ''");
            for (Map<String, Object> row : missing) {
                long itemId = ((Number) row.get("id")).longValue();
                long ownerId = ((Number) row.get("ownerId")).longValue();
                Map<String, Object> def = db.one(
                        "select region, address, location from user_address where user_id=? order by is_default desc, is_top desc, created_at desc limit 1",
                        ownerId);
                String city = null;
                if (def != null) {
                    city = AddressService.extractCity(def.get("region"), def.get("address"), def.get("location"));
                }
                if (city == null) {
                    city = AddressService.extractCity(row.get("address"), row.get("location"));
                }
                if (city == null) {
                    city = AddressService.DEFAULT_CITY;
                }
                db.update("update item set city=? where id=?", city, itemId);
            }
        } catch (RuntimeException e) {
            System.err.println("[schema] 跳过 item.city 回填：" + e.getMessage());
        }
    }

    /** v2.1 信用分明细：旧演示库升级时补建 */
    @Bean
    public ApplicationRunner creditLogTable(Database db) {
        return args -> db.update("create table if not exists credit_log (" +
                "id bigint primary key auto_increment," +
                "user_id bigint not null," +
                "delta int not null comment '本次变更分值'," +
                "before_score int not null," +
                "after_score int not null," +
                "reason varchar(255) not null," +
                "ref_type varchar(30) default null," +
                "ref_id bigint default null," +
                "created_at datetime not null default current_timestamp," +
                "key idx_credit_user_time (user_id, created_at)," +
                "key idx_credit_ref (ref_type, ref_id)" +
                ") engine=InnoDB default charset=utf8mb4");
    }

    /** v2.1 站内通知：旧演示库升级时补建 */
    @Bean
    public ApplicationRunner notificationTable(Database db) {
        return args -> db.update("create table if not exists notification (" +
                "id bigint primary key auto_increment," +
                "user_id bigint not null," +
                "type varchar(50) not null," +
                "title varchar(100) not null," +
                "content varchar(500) not null," +
                "ref_type varchar(30) default null," +
                "ref_id bigint default null," +
                "created_at datetime not null default current_timestamp," +
                "read_at datetime default null," +
                "key idx_notification_user_read (user_id, read_at, id)" +
                ") engine=InnoDB default charset=utf8mb4");
    }

    private void addColumnIfMissing(Database db, String column, String definition) {
        addColumnIfMissing(db, "item", column, definition);
    }

    private void addColumnIfMissing(Database db, String table, String column, String definition) {
        Long exists = db.count(
            "select count(*) from information_schema.columns where table_schema = database() and table_name = ? and column_name = ?",
            table, column);
        if (exists == null || exists == 0) {
            try {
                db.update("alter table " + table + " add column " + column + " " + definition);
            } catch (RuntimeException e) {
                // 演示账号只有读写权限时，建表由 docs/db/schema.sql 或管理员执行
                System.err.println("[schema] 跳过 " + table + "." + column + "：" + e.getMessage());
            }
        }
    }
}

