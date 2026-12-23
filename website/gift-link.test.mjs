import assert from 'node:assert/strict'
import test from 'node:test'
import { pack, unpack } from './gift-link.js'

const NAMES = [['Ann', 'Bob'], ['Анна & <b>Co</b> #1', ''], ['', '小明 🎁'], ['я'.repeat(40), '🎄'.repeat(20)]]

test('names come back letter for letter', () => {
  for (const [to, from] of NAMES) assert.deepEqual(unpack('next-year', pack('next-year', to, from)), [to, from])
})

test('a link needs no escaping, and has no readable names', () => {
  for (const [to, from] of NAMES) assert.match(pack('next-year', to, from), /^[A-Za-z0-9_-]+$/)
  assert.ok(!atob(pack('next-year', 'Annabel', 'Bobby').replaceAll('-', '+').replaceAll('_', '/')).includes('Annabel'))
})

test('a changed or cut link has no names', () => {
  const code = pack('next-year', 'Ann', 'Bob')
  for (let i = 0; i < code.length - 1; i++) assert.equal(unpack('next-year', code.slice(0, i) + (code[i] === 'A' ? 'B' : 'A') + code.slice(i + 1)), null)
  for (let i = 0; i < code.length; i++) assert.equal(unpack('next-year', code.slice(0, i)), null)
  assert.equal(unpack('you-are-you', code), null)
  for (const other of ['', 'gift', 'picture', 'to=Ann&from=Bob', '%%%']) assert.equal(unpack('next-year', other), null)
})
