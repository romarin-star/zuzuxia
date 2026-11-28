package com.zuzuxia.service;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Map;
import com.zuzuxia.common.*;
public final class Inputs {
    private Inputs(){}
    public static void require(boolean ok,ResultCode code){if(!ok)throw new BizException(code);}
    public static String text(Map<String,Object>b,String key,int min,int max){String s=b.get(key)==null?"":b.get(key).toString().trim();require(s.length()>=min&&s.length()<=max,ResultCode.PARAM_ERROR);return s;}
    public static long id(Object v){try{long n=Long.parseLong(String.valueOf(v));require(n>0,ResultCode.PARAM_ERROR);return n;}catch(NumberFormatException e){throw new BizException(ResultCode.PARAM_ERROR);}}
    public static BigDecimal money(Object v,boolean zero){try{var n=new BigDecimal(String.valueOf(v));require(n.scale()<=2&&n.compareTo(BigDecimal.valueOf(99999999))<=0&&(zero?n.signum()>=0:n.signum()>0),ResultCode.PARAM_ERROR);return n.setScale(2);}catch(NumberFormatException e){throw new BizException(ResultCode.PARAM_ERROR);}}
    public static LocalDate date(Object v){try{return LocalDate.parse(String.valueOf(v));}catch(Exception e){throw new BizException(ResultCode.PARAM_ERROR);}}
    public static BigDecimal decimal(Map<String,Object> row,String k){return new BigDecimal(row.get(k).toString());}
}
