export function buildSearchSuggestions(keyword, categories = [], items = [], users = []) {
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
    ...(Array.isArray(users) ? users.slice(0, 3) : []).map(user => ({
      key: `user:${user.id}`,
      kind: 'user',
      label: user.nickname || user.username || `用户 #${user.id}`,
      user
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
  if (suggestion?.kind === 'user') {
    return { type: 'user', userId: Number(suggestion.user?.id) }
  }
  if (suggestion?.kind === 'item') {
    return { type: 'item', itemId: Number(suggestion.item?.id) }
  }
  return { type: 'search', keyword: String(suggestion?.keyword || '').trim() }
}
