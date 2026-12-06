/**
 * 智能收货地址解析工具（仿淘宝 / 京东 / 拼多多地址粘贴识别）。
 *
 * 支持：
 * 1. 带标签格式（收货人 / 手机号码 / 所在地区 / 详细地址 / 邮编等，冒号或【】分隔）
 * 2. 无标签自由拼接格式（姓名、电话、省市区、详细地址任意顺序，支持空格/逗号/换行甚至无分隔粘连）
 * 3. 11 位手机号（含 +86、空格、短横线）与区号固话
 * 4. 中国大陆省级行政区（含简称与直辖市）、地级市/自治州/地区/盟、区/县/县级市提取
 */

const MUNICIPALITIES = [
  { short: '北京', full: '北京市' },
  { short: '天津', full: '天津市' },
  { short: '上海', full: '上海市' },
  { short: '重庆', full: '重庆市' }
]

const PROVINCES = [
  { short: '黑龙江', full: '黑龙江省' },
  { short: '内蒙古', full: '内蒙古自治区' },
  { short: '新疆', full: '新疆维吾尔自治区' },
  { short: '广西', full: '广西壮族自治区' },
  { short: '宁夏', full: '宁夏回族自治区' },
  { short: '西藏', full: '西藏自治区' },
  { short: '香港', full: '香港特别行政区' },
  { short: '澳门', full: '澳门特别行政区' },
  { short: '河北', full: '河北省' },
  { short: '山西', full: '山西省' },
  { short: '辽宁', full: '辽宁省' },
  { short: '吉林', full: '吉林省' },
  { short: '江苏', full: '江苏省' },
  { short: '浙江', full: '浙江省' },
  { short: '安徽', full: '安徽省' },
  { short: '福建', full: '福建省' },
  { short: '江西', full: '江西省' },
  { short: '山东', full: '山东省' },
  { short: '河南', full: '河南省' },
  { short: '湖北', full: '湖北省' },
  { short: '湖南', full: '湖南省' },
  { short: '广东', full: '广东省' },
  { short: '海南', full: '海南省' },
  { short: '四川', full: '四川省' },
  { short: '贵州', full: '贵州省' },
  { short: '云南', full: '云南省' },
  { short: '陕西', full: '陕西省' },
  { short: '甘肃', full: '甘肃省' },
  { short: '青海', full: '青海省' },
  { short: '台湾', full: '台湾省' }
]

const ALL_PROVINCIAL = [...MUNICIPALITIES, ...PROVINCES].sort(
  (a, b) => b.full.length - a.full.length || b.short.length - a.short.length
)

const MUNICIPALITY_FULL_SET = new Set(MUNICIPALITIES.map((m) => m.full))

// 常见以「区」结尾但属于详细地址（非行政区）的后缀，避免误切「科技园南区」「阳光小区」等
const NON_ADMIN_DISTRICT_RE =
  /(小区|社区|园区|景区|校区|厂区|片区|生活区|住宅区|办公区|商业区|工业区|物流区|东区|西区|南区|北区|中区|一区|二区|三区|四区|五区|六区|[A-Za-z0-9]区)$/

// 常见地址特征词，用于区分详细地址与收货人姓名
const ADDRESS_HINT_RE =
  /(省|市|区|县|州|盟|旗|镇|乡|街道|路|街|道|巷|弄|胡同|号|栋|幢|座|单元|楼|层|室|房|户|村|组|广场|大厦|大楼|小区|社区|花园|家园|公寓|中心|学院|大学|学校|医院|公园|写字楼|科技园|软件园|商业街|步行街|门面|门口|北门|南门|东门|西门|附近|对面)/

const LABEL_PATTERNS = [
  { key: 'receiverName', labels: ['收货人姓名', '收件人姓名', '收货人', '收件人', '联系人', '姓名'] },
  { key: 'receiverPhone', labels: ['手机号码', '联系电话', '联系方式', '手机号', '手机', '电话', '座机'] },
  { key: 'region', labels: ['所在地区', '省市区', '地区'] },
  { key: 'address', labels: ['详细地址', '收货地址', '取货地址', '街道地址', '地址'] },
  { key: 'postalCode', labels: ['邮政编码', '邮编'] }
]

const ALL_LABELS_SORTED = LABEL_PATTERNS.flatMap((g) => g.labels).sort((a, b) => b.length - a.length)
const LABEL_KEY_MAP = new Map(LABEL_PATTERNS.flatMap((g) => g.labels.map((l) => [l, g.key])))

function escapeRegExp(str) {
  return str.replace(/[.*+?^${}()|[\]\\]/g, '\\$&')
}

function normalizeText(raw) {
  return String(raw || '')
    .replace(/\r\n?/g, '\n')
    .replace(/\u3000/g, ' ')
    .replace(/[：]/g, ':')
    .replace(/[，]/g, ',')
    .replace(/[；]/g, ';')
    .replace(/【([^】]{1,8})】/g, (_, lbl) => (LABEL_KEY_MAP.has(lbl.trim()) ? `${lbl.trim()}:` : ` ${lbl} `))
    .replace(/[ \t]+/g, ' ')
    .trim()
}

function cleanEdgePunct(s) {
  return String(s || '')
    .replace(/^[\s,;:。、\-—/]+/, '')
    .replace(/[\s,;:。、\-—/]+$/, '')
    .trim()
}

/** 提取并规范化电话号码（支持手机号含 +86/空格/短横线，以及区号固话） */
function extractPhone(text) {
  // 1. 中国大陆 11 位手机号（允许中间夹杂空格或短横线）
  const mobileRe = /(?<!\d)(?:\+?86[\s-]?)?(1[3-9](?:[\s-]?\d){9})(?!\d)/
  const mobileMatch = text.match(mobileRe)
  if (mobileMatch) {
    const digits = mobileMatch[1].replace(/[\s-]/g, '')
    if (/^1[3-9]\d{9}$/.test(digits)) {
      const rest = text.slice(0, mobileMatch.index) + ' || ' + text.slice(mobileMatch.index + mobileMatch[0].length)
      return { phone: digits, rest }
    }
  }

  // 2. 固定电话（0xx-xxxxxxxx 或 0xxx-xxxxxxx，可选分机号）
  const landlineRe = /(?<!\d)(0\d{2,3}[\s-]?\d{7,8}(?:-\d{1,4})?)(?!\d)/
  const landlineMatch = text.match(landlineRe)
  if (landlineMatch) {
    const normalized = landlineMatch[1].replace(/\s+/g, '-')
    const rest = text.slice(0, landlineMatch.index) + ' || ' + text.slice(landlineMatch.index + landlineMatch[0].length)
    return { phone: normalized, rest }
  }

  return { phone: '', rest: text }
}

/** 去除粘贴文本中携带的 6 位邮编噪声 */
function stripPostalCode(text) {
  return text
    .replace(/(?:邮政编码|邮编)\s*:?\s*\d{6}(?!\d)/g, ' || ')
    .replace(/(^|[\s,;|])\d{6}(?=$|[\s,;|])/g, '$1')
}

/** 匹配合法的区/县/县级市片段（从文本头部开始，非贪婪避免吞掉后续地址里的「区」） */
function matchDistrictAtStart(str) {
  const s = str.replace(/^\s+/, '')
  const re = /^([\u4e00-\u9fa5]{1,8}?(?:自治县|自治旗|高新技术产业开发区|经济技术开发区|新区|区|县|旗|市))/
  const m = s.match(re)
  if (!m) return null
  const candidate = m[1]
  // 过滤明显属于详细地址而非行政区的词，例如「科技园南区」「阳光小区」
  if (NON_ADMIN_DISTRICT_RE.test(candidate)) return null
  // 单字「区」「县」「市」无效
  if (candidate.length < 2) return null
  return { value: candidate, rest: s.slice(m[0].length).replace(/^\s+/, '') }
}

/** 匹配地级市 / 自治州 / 地区 / 盟（从文本头部开始，非贪婪避免吞掉紧随的县级市，且 州(?!市) 避免把「杭州市/广州市」误切成「杭州」） */
function matchCityAtStart(str) {
  const s = str.replace(/^\s+/, '')
  const re = /^([\u4e00-\u9fa5]{1,10}?(?:自治州|地区|盟|市|州(?!市)))/
  const m = s.match(re)
  if (!m) return null
  const candidate = m[1]
  if (candidate.length < 2) return null
  return { value: candidate, rest: s.slice(m[0].length).replace(/^\s+/, '') }
}

/**
 * 在单段文本中查找并切分「所在地区」与「详细地址」。
 * 如果省市区前紧挨着短文本（如 `张三四川省成都市...`），一并返回 prefix 供姓名识别。
 */
function splitRegionAndDetail(segment) {
  const text = cleanEdgePunct(segment)
  if (!text) return null

  // 1. 尝试匹配省级行政区（全称优先，其次简称）
  let bestProv = null
  for (const p of ALL_PROVINCIAL) {
    const idxFull = text.indexOf(p.full)
    if (idxFull !== -1) {
      if (!bestProv || idxFull < bestProv.index || (idxFull === bestProv.index && p.full.length > bestProv.matchedLen)) {
        bestProv = { index: idxFull, matchedLen: p.full.length, full: p.full }
      }
      continue
    }
    const idxShort = text.indexOf(p.short)
    if (idxShort !== -1) {
      // 确保简称后不是明显无关词（例如避免单字误匹配，此处所有省级简称至少 2 字）
      if (!bestProv || idxShort < bestProv.index || (idxShort === bestProv.index && p.short.length > bestProv.matchedLen)) {
        bestProv = { index: idxShort, matchedLen: p.short.length, full: p.full }
      }
    }
  }

  if (bestProv) {
    const prefix = cleanEdgePunct(text.slice(0, bestProv.index))
    let rest = text.slice(bestProv.index + bestProv.matchedLen).replace(/^\s+/, '')
    const parts = [bestProv.full]

    if (MUNICIPALITY_FULL_SET.has(bestProv.full)) {
      // 直辖市可能写成「北京市 北京市 朝阳区」或「北京市 市辖区 朝阳区」
      if (rest.startsWith(bestProv.full)) {
        rest = rest.slice(bestProv.full.length).replace(/^\s+/, '')
      } else if (rest.startsWith('市辖区')) {
        rest = rest.slice(3).replace(/^\s+/, '')
      }
      const dist = matchDistrictAtStart(rest)
      if (dist) {
        parts.push(dist.value)
        rest = dist.rest
      }
    } else {
      const city = matchCityAtStart(rest)
      if (city) {
        parts.push(city.value)
        rest = city.rest
        const dist = matchDistrictAtStart(rest)
        if (dist) {
          parts.push(dist.value)
          rest = dist.rest
        }
      } else {
        // 省直辖县/区（如「海南省三亚市」已被 city 匹配，或「浙江省义乌市」等）
        const dist = matchDistrictAtStart(rest)
        if (dist) {
          parts.push(dist.value)
          rest = dist.rest
        }
      }
    }

    return {
      prefix,
      region: parts.join(' '),
      detail: cleanEdgePunct(rest)
    }
  }

  // 2. 未写省份时，尝试从段首匹配「地级市/自治州 + 区县/县级市」（如「成都市武侯区...」「凉山州西昌市...」「西昌市...」）
  const cityFirst = matchCityAtStart(text)
  if (cityFirst) {
    const parts = [cityFirst.value]
    let rest = cityFirst.rest
    const dist = matchDistrictAtStart(rest)
    if (dist) {
      parts.push(dist.value)
      rest = dist.rest
    }
    return {
      prefix: '',
      region: parts.join(' '),
      detail: cleanEdgePunct(rest)
    }
  }

  return null
}

/** 判断一个短片段是否像收货人姓名（不含地址词、不含数字、长度合理） */
function looksLikeName(token) {
  const s = cleanEdgePunct(token)
  if (!s || s.length > 12) return false
  if (/\d/.test(s)) return false
  if (ADDRESS_HINT_RE.test(s)) return false
  // 中文姓名（2-6 字，含「张先生/陈阿姨」等常见称呼）或英文名
  if (/^[\u4e00-\u9fa5·]{2,6}$/.test(s)) return true
  if (/^[A-Za-z][A-Za-z\s.'-]{1,15}$/.test(s)) return true
  return false
}

/** 格式化独立提供的所在地区字符串（例如将「四川省凉山州西昌市」规整为「四川省 凉山州 西昌市」） */
function formatRegionString(rawRegion) {
  const cleaned = cleanEdgePunct(rawRegion)
  if (!cleaned) return ''
  const split = splitRegionAndDetail(cleaned)
  if (split && !split.prefix && !split.detail) {
    return split.region
  }
  return cleaned.replace(/\s+/g, ' ')
}

/** 尝试按显式标签（收货人: / 手机号: / 所在地区: / 详细地址:）解析 */
function parseLabeled(text) {
  const labelAlt = ALL_LABELS_SORTED.map(escapeRegExp).join('|')
  const re = new RegExp(`(?:^|[\\n,;|\\s])(${labelAlt})\\s*:\\s*`, 'g')
  const matches = []
  let m
  while ((m = re.exec(text)) !== null) {
    matches.push({
      label: m[1],
      key: LABEL_KEY_MAP.get(m[1]),
      start: m.index,
      valueStart: m.index + m[0].length
    })
  }
  if (!matches.length) return null

  const out = { receiverName: '', receiverPhone: '', region: '', address: '' }
  for (let i = 0; i < matches.length; i++) {
    const cur = matches[i]
    const nextStart = i + 1 < matches.length ? matches[i + 1].start : text.length
    const rawVal = cleanEdgePunct(text.slice(cur.valueStart, nextStart).replace(/\n+/g, ' '))
    if (!rawVal || cur.key === 'postalCode') continue
    if (cur.key === 'receiverPhone') {
      const { phone } = extractPhone(rawVal)
      out.receiverPhone = phone || rawVal.replace(/[\s-]/g, '')
    } else if (cur.key === 'region') {
      out.region = formatRegionString(rawVal)
    } else if (cur.key === 'address') {
      out.address = out.address ? `${out.address} ${rawVal}` : rawVal
    } else if (cur.key === 'receiverName') {
      out.receiverName = rawVal
    }
  }

  // 如果存在标签前的未标注内容，也尝试补全缺失字段
  const beforeFirst = cleanEdgePunct(text.slice(0, matches[0].start))
  if (beforeFirst) {
    const fallback = parseFreeform(beforeFirst)
    if (!out.receiverName && fallback.receiverName) out.receiverName = fallback.receiverName
    if (!out.receiverPhone && fallback.receiverPhone) out.receiverPhone = fallback.receiverPhone
    if (!out.region && fallback.region) out.region = fallback.region
    if (!out.address && fallback.address) out.address = fallback.address
  }

  // 若标签中只给了「收货地址」未单独给「所在地区」，自动从地址中拆出省市区
  if (!out.region && out.address) {
    const split = splitRegionAndDetail(out.address)
    if (split && split.region) {
      out.region = split.region
      out.address = split.detail || out.address
      if (!out.receiverName && split.prefix && looksLikeName(split.prefix)) {
        out.receiverName = split.prefix
      }
    }
  } else if (out.region && out.address) {
    // 防止用户把省市区也重复写进详细地址开头
    const compactRegion = out.region.replace(/\s+/g, '')
    if (out.address.startsWith(compactRegion)) {
      const trimmed = cleanEdgePunct(out.address.slice(compactRegion.length))
      if (trimmed) out.address = trimmed
    }
  }

  // 如果地址中仍夹带手机号或姓名，做一次清理补全
  if (!out.receiverPhone && out.address) {
    const { phone, rest } = extractPhone(out.address)
    if (phone) {
      out.receiverPhone = phone
      out.address = cleanEdgePunct(rest.replace(/\s*\|\|\s*/g, ' '))
    }
  }

  return out
}

/** 自由文本解析（无标签格式） */
function parseFreeform(text) {
  let working = stripPostalCode(text)
  const { phone, rest } = extractPhone(working)
  working = rest

  const rawSegments = working
    .split(/(?:\|\||\n|,|;)+/)
    .map((s) => cleanEdgePunct(s))
    .filter(Boolean)

  let receiverName = ''
  let region = ''
  let address = ''
  const leftover = []

  // 先在各段中寻找带行政区划的地址段
  let regionSegIdx = -1
  let regionSplit = null
  for (let i = 0; i < rawSegments.length; i++) {
    const seg = rawSegments[i]
    const split = splitRegionAndDetail(seg)
    if (split && split.region) {
      regionSegIdx = i
      regionSplit = split
      break
    }
  }

  if (regionSplit) {
    region = regionSplit.region
    let detail = regionSplit.detail

    // 省市区前面的短前缀（例如「张三 四川省...」或「张三四川省...」）
    if (regionSplit.prefix) {
      const preTokens = regionSplit.prefix.split(/\s+/).filter(Boolean)
      if (preTokens.length === 1 && looksLikeName(preTokens[0])) {
        receiverName = preTokens[0]
      } else {
        leftover.push(...preTokens)
      }
    }

    // 检查详细地址末尾是否以空格隔开粘着收货人姓名（如「科华北路65号 李四」）
    if (detail) {
      const spaceTokens = detail.split(/\s+/).filter(Boolean)
      if (spaceTokens.length >= 2) {
        const tail = spaceTokens[spaceTokens.length - 1]
        if (!receiverName && looksLikeName(tail)) {
          receiverName = tail
          detail = spaceTokens.slice(0, -1).join(' ')
        }
      }
    }
    address = detail

    // 处理其他分段：短的非地址词作为姓名，其余拼入详细地址
    for (let i = 0; i < rawSegments.length; i++) {
      if (i === regionSegIdx) continue
      const seg = rawSegments[i]
      if (!receiverName && looksLikeName(seg)) {
        receiverName = seg
      } else {
        leftover.push(seg)
      }
    }
  } else {
    // 没匹配到行政区划：按空格进一步拆分，识别姓名与详细地址
    const tokens = rawSegments.flatMap((seg) => seg.split(/\s+/)).filter(Boolean)
    const addrParts = []
    for (const tok of tokens) {
      if (!receiverName && looksLikeName(tok)) {
        receiverName = tok
      } else {
        addrParts.push(tok)
      }
    }
    address = addrParts.join(' ')
  }

  // 若仍有剩余分段，尝试提取姓名或补入详细地址
  const extraAddr = []
  for (const item of leftover) {
    if (!receiverName && looksLikeName(item)) {
      receiverName = item
    } else if (item) {
      extraAddr.push(item)
    }
  }
  if (extraAddr.length) {
    address = [address, ...extraAddr].filter(Boolean).join(' ')
  }

  return {
    receiverName: cleanEdgePunct(receiverName),
    receiverPhone: phone,
    region: cleanEdgePunct(region),
    address: cleanEdgePunct(address)
  }
}

/**
 * 智能解析用户粘贴的收货地址文本。
 * @param {string} rawText 原始粘贴内容
 * @returns {{
 *   receiverName: string,
 *   receiverPhone: string,
 *   region: string,
 *   address: string,
 *   recognizedFields: string[]
 * }}
 */
export function parseSmartAddress(rawText) {
  const normalized = normalizeText(rawText)
  if (!normalized) {
    return {
      receiverName: '',
      receiverPhone: '',
      region: '',
      address: '',
      recognizedFields: []
    }
  }

  const labeled = parseLabeled(normalized)
  const result = labeled || parseFreeform(normalized)

  const recognizedFields = []
  if (result.receiverName) recognizedFields.push('收货人')
  if (result.receiverPhone) recognizedFields.push('电话')
  if (result.region) recognizedFields.push('所在地区')
  if (result.address) recognizedFields.push('详细地址')

  return {
    receiverName: result.receiverName || '',
    receiverPhone: result.receiverPhone || '',
    region: result.region || '',
    address: result.address || '',
    recognizedFields
  }
}
