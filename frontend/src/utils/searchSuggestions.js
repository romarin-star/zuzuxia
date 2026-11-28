export function buildSearchSuggestions(keyword, categories = [], items = []) {
  const term = String(keyword || '').trim()
  if (!term) return []

  const normalized = term.toLocaleLowerCase()
  const matchedCategories = categories
    .filter(category => String(category.name || '').toLocaleLowerCase().includes(normalized))
    .slice(0, 2)

  return [
    { key: `keyword:${term}`, kind: 'keyword', label: `搜索“${term}”`, keyword: term },
    ...matchedCategories.map(category => ({
      key: `category:${category.id}`,
      kind: 'category',
      label: category.name,
      categoryId: Number(category.id)
    })),
    ...items.slice(0, 5).map(item => ({
      key: `item:${item.id}`,
      kind: 'item',
      label: item.title,
      item
    }))
  ]
}

export function suggestionAction(suggestion) {
  if (suggestion?.kind === 'category') {
    return { type: 'category', categoryId: Number(suggestion.categoryId) }
  }
  if (suggestion?.kind === 'item') {
    return { type: 'item', itemId: Number(suggestion.item?.id) }
  }
  return { type: 'search', keyword: String(suggestion?.keyword || '').trim() }
}
