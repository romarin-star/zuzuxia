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
