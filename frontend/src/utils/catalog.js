export function catalogQuery(params = {}) {
  const positive = value => Number.isSafeInteger(Number(value)) && Number(value) > 0
  return {
    keyword: typeof params.keyword === 'string' ? params.keyword.trim() : '',
    categoryId: positive(params.categoryId) ? Number(params.categoryId) : '',
    sort: ['latest', 'hot', 'priceAsc', 'priceDesc', 'recommend'].includes(params.sort) ? params.sort : 'latest',
    page: positive(params.page) ? Number(params.page) : 1,
    size: 12
  }
}
