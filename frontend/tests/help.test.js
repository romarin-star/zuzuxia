import test from 'node:test'
import assert from 'node:assert/strict'
import { readFileSync } from 'node:fs'
import { HELP_GROUPS, HELP_TOPICS, DEFAULT_HELP_TOPIC } from '../src/utils/helpContent.js'

test('every help group topic exists and has non-empty title, subtitle, and sections', () => {
  assert.ok(HELP_TOPICS[DEFAULT_HELP_TOPIC])
  const keys = HELP_GROUPS.flatMap((g) => g.topics)
  assert.ok(keys.length >= 10)
  for (const key of keys) {
    const topic = HELP_TOPICS[key]
    assert.ok(topic, `missing help topic: ${key}`)
    assert.ok(topic.title.length > 0)
    assert.ok(topic.subtitle.length > 0)
    assert.ok(Array.isArray(topic.sections) && topic.sections.length > 0)
  }
})

test('footer links wire every informational entry to its dedicated help page', () => {
  const layout = readFileSync(new URL('../src/layouts/UserLayout.vue', import.meta.url), 'utf8')
  const router = readFileSync(new URL('../src/router/index.js', import.meta.url), 'utf8')

  assert.match(router, /path:'help\/:topic'[\s\S]*?views\/user\/HelpCenter\.vue[\s\S]*?requiresAuth:false/)

  for (const path of [
    '/help/about',
    '/help/guide',
    '/help/credit',
    '/help/safety',
    '/help/rental-flow',
    '/help/deposit',
    '/help/return',
    '/help/dispute',
    '/help/terms',
    '/help/privacy',
    '/popular',
    '/items',
    '/publish',
    '/favorites',
    '/follows'
  ]) {
    assert.ok(layout.includes(path), `UserLayout footer missing link to ${path}`)
  }
})
