package com.zuzuxia.mapper;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.stereotype.Repository;
import java.sql.Statement;
import java.util.*;

/** Parameterized SQL gateway. Identifiers are constants supplied by services, never request data. */
@Repository
public class Database {
    private final JdbcTemplate jdbc;
    public Database(JdbcTemplate jdbc) { this.jdbc=jdbc; }
    public List<Map<String,Object>> rows(String sql,Object...args) {
        return jdbc.query(sql,(rs,n)->{
            Map<String,Object> row=new LinkedHashMap<>();var meta=rs.getMetaData();
            for(int i=1;i<=meta.getColumnCount();i++) {
                String name=meta.getColumnLabel(i);var matcher=java.util.regex.Pattern.compile("_([a-z])").matcher(name);
                name=matcher.replaceAll(m->m.group(1).toUpperCase());Object value=rs.getObject(i);
                if(value instanceof java.sql.Timestamp t)value=t.toLocalDateTime().toString();
                if(value instanceof java.sql.Date d)value=d.toLocalDate().toString();
                row.put(name,value);
            }return row;
        },args);
    }
    public Map<String,Object> one(String sql,Object...args) { var rows=rows(sql,args);return rows.isEmpty()?null:rows.getFirst(); }
    public long count(String sql,Object...args){return jdbc.queryForObject(sql,Long.class,args);}
    public int update(String sql,Object...args){return jdbc.update(sql,args);}
    public long insert(String sql,Object...args){
        var key=new GeneratedKeyHolder();jdbc.update(c->{var s=c.prepareStatement(sql,Statement.RETURN_GENERATED_KEYS);for(int i=0;i<args.length;i++)s.setObject(i+1,args[i]);return s;},key);
        return Objects.requireNonNull(key.getKey()).longValue();
    }
    public Map<String,Object> page(String select,String from,List<Object> args,int page,int size,String order){
        page=Math.max(1,page);size=Math.max(1,Math.min(100,size));long total=count("select count(*) "+from,args.toArray());
        var all=new ArrayList<>(args);all.add(size);all.add((page-1)*size);
        return Map.of("total",total,"list",rows("select "+select+" "+from+" order by "+order+" limit ? offset ?",all.toArray()));
    }
}
