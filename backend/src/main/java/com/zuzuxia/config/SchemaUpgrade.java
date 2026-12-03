package com.zuzuxia.config;

import com.zuzuxia.mapper.Database;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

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
            addColumnIfMissing(db, "address", "VARCHAR(200) DEFAULT NULL COMMENT '取件点详细地址'");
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
                        "created_at datetime default current_timestamp," +
                        "key idx_user (user_id)) engine=InnoDB default charset=utf8mb4");
            } catch (RuntimeException e) {
                System.err.println("[schema] 跳过 user_address：" + e.getMessage());
            }
        };
    }

    private void addColumnIfMissing(Database db, String column, String definition) {
        Long exists = db.count(
            "select count(*) from information_schema.columns where table_schema = database() and table_name = 'item' and column_name = ?",
            column);
        if (exists == null || exists == 0) {
            try {
                db.update("alter table item add column " + column + " " + definition);
            } catch (RuntimeException e) {
                // 演示账号只有读写权限时，建表由 docs/db/schema.sql 或管理员执行
                System.err.println("[schema] 跳过 " + column + "：" + e.getMessage());
            }
        }
    }
}
