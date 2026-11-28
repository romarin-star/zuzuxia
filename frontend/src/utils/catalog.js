export function catalogQuery(params = {}) {
  const positive = value => Number.isSafeInteger(Number(value)) && Number(value) > 0
  return {
    keyword: typeof params.keyword === 'string' ? params.keyword.trim() : '',
    categoryId: positive(params.categoryId) ? Number(params.categoryId) : '',
    sort: ['latest', 'hot', 'priceAsc', 'priceDesc', 'recommend'].includes(params.sort) ? params.sort : 'latest',
    page: positive(params.page) ? Number(params.page) : 1,
    // scope=all 表示「看全部物品的完整列表」，用于和目录页（默认）区分
    scope: params.scope === 'all' ? 'all' : '',
    size: 12
  }
}
