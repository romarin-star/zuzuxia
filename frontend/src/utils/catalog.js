export function catalogQuery(params = {}) {
  const positive = value => Number.isSafeInteger(Number(value)) && Number(value) > 0
  return {
    keyword: typeof params.keyword === 'string' ? params.keyword.trim() : '',
    categoryId: positive(params.categoryId) ? Number(params.categoryId) : '',
    sort: ['latest', 'hot', 'priceAsc', 'priceDesc', 'recommend'].includes(params.sort) ? params.sort : 'latest',
    page: positive(params.page) ? Number(params.page) : 1,
    // scope=all 表示「全部物品」完整列表，scope=latest 表示「最新上架」视图
    scope: params.scope === 'all' ? 'all' : params.scope === 'latest' ? 'latest' : '',
    size: 12
  }
}
