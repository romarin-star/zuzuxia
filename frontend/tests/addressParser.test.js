import test from 'node:test'
import assert from 'node:assert/strict'
import { parseSmartAddress } from '../src/utils/addressParser.js'

test('parseSmartAddress: 空格分隔的标准顺序（姓名 手机 省市区详细地址）', () => {
  const res = parseSmartAddress('张三 13800138000 四川省凉山州西昌市航天大道一段20号')
  assert.equal(res.receiverName, '张三')
  assert.equal(res.receiverPhone, '13800138000')
  assert.equal(res.region, '四川省 凉山州 西昌市')
  assert.equal(res.address, '航天大道一段20号')
  assert.deepEqual(res.recognizedFields, ['收货人', '电话', '所在地区', '详细地址'])
})

test('parseSmartAddress: 淘宝/京东多行带标签粘贴（含全角冒号与短横线手机号）', () => {
  const input = `收货人：林晓明
手机号码：139-8888-6666
所在地区：四川省凉山彝族自治州西昌市
详细地址：火把广场南门3栋2单元501室
邮编：615000`
  const res = parseSmartAddress(input)
  assert.equal(res.receiverName, '林晓明')
  assert.equal(res.receiverPhone, '13988886666')
  assert.equal(res.region, '四川省 凉山彝族自治州 西昌市')
  assert.equal(res.address, '火把广场南门3栋2单元501室')
})

test('parseSmartAddress: 地址在前、姓名和手机号在后', () => {
  const res = parseSmartAddress('四川省成都市武侯区科华北路65号世外桃源广场 李四 13912345678')
  assert.equal(res.receiverName, '李四')
  assert.equal(res.receiverPhone, '13912345678')
  assert.equal(res.region, '四川省 成都市 武侯区')
  assert.equal(res.address, '科华北路65号世外桃源广场')
})

test('parseSmartAddress: 手机号在前（含空格）+ 逗号分隔 + 直辖市', () => {
  const res = parseSmartAddress('138 0013 8000，王五，北京市朝阳区建国路88号SOHO现代城A座1001')
  assert.equal(res.receiverName, '王五')
  assert.equal(res.receiverPhone, '13800138000')
  assert.equal(res.region, '北京市 朝阳区')
  assert.equal(res.address, '建国路88号SOHO现代城A座1001')
})

test('parseSmartAddress: 姓名与手机号、地址无空格粘连', () => {
  const res = parseSmartAddress('张三13800138000四川省成都市高新区天府大道中段500号')
  assert.equal(res.receiverName, '张三')
  assert.equal(res.receiverPhone, '13800138000')
  assert.equal(res.region, '四川省 成都市 高新区')
  assert.equal(res.address, '天府大道中段500号')
})

test('parseSmartAddress: 不误切「科技园南区」等非行政区后缀', () => {
  const res = parseSmartAddress('广东省深圳市南山区科技园南区高新南一道1号 陈思思 15868123456')
  assert.equal(res.receiverName, '陈思思')
  assert.equal(res.receiverPhone, '15868123456')
  assert.equal(res.region, '广东省 深圳市 南山区')
  assert.equal(res.address, '科技园南区高新南一道1号')
})

test('parseSmartAddress: 直辖市简称（上海浦东新区）与带 +86 手机号', () => {
  const res = parseSmartAddress('上海浦东新区张江高科技园区科苑路88号 周杰 +86 13611112222')
  assert.equal(res.receiverName, '周杰')
  assert.equal(res.receiverPhone, '13611112222')
  assert.equal(res.region, '上海市 浦东新区')
  assert.equal(res.address, '张江高科技园区科苑路88号')
})

test('parseSmartAddress: 无省份前缀（市/州开头）、固定电话与 6 位邮编清理', () => {
  const res = parseSmartAddress('西昌市航天大道20号 张三 0834-3221111 615000')
  assert.equal(res.receiverName, '张三')
  assert.equal(res.receiverPhone, '0834-3221111')
  assert.equal(res.region, '西昌市')
  assert.equal(res.address, '航天大道20号')
})

test('parseSmartAddress: 【】标签格式解析', () => {
  const res = parseSmartAddress('【收件人】赵六 【手机】18612345678 【地址】浙江省杭州市西湖区文三路90号东部软件园3号楼')
  assert.equal(res.receiverName, '赵六')
  assert.equal(res.receiverPhone, '18612345678')
  assert.equal(res.region, '浙江省 杭州市 西湖区')
  assert.equal(res.address, '文三路90号东部软件园3号楼')
})

test('parseSmartAddress: 自治州 + 自治县与不误切小区名', () => {
  const res = parseSmartAddress('王阿姨 15900001111 四川省凉山彝族自治州木里藏族自治县阳光小区3栋1单元')
  assert.equal(res.receiverName, '王阿姨')
  assert.equal(res.receiverPhone, '15900001111')
  assert.equal(res.region, '四川省 凉山彝族自治州 木里藏族自治县')
  assert.equal(res.address, '阳光小区3栋1单元')
})

test('parseSmartAddress: 无省份州+县级市开头（凉山州西昌市）', () => {
  const res = parseSmartAddress('张小凡 13800138000 凉山州西昌市东城街道胜利路88号')
  assert.equal(res.receiverName, '张小凡')
  assert.equal(res.receiverPhone, '13800138000')
  assert.equal(res.region, '凉山州 西昌市')
  assert.equal(res.address, '东城街道胜利路88号')
})

test('parseSmartAddress: 空字符串返回空字段', () => {
  const res = parseSmartAddress('   ')
  assert.equal(res.receiverName, '')
  assert.equal(res.receiverPhone, '')
  assert.equal(res.region, '')
  assert.equal(res.address, '')
  assert.deepEqual(res.recognizedFields, [])
})
