// node --test service/worker.test.mjs
import { test, beforeEach } from 'node:test'
import assert from 'node:assert/strict'
import { generateKeyPairSync } from 'node:crypto'
import worker, { sign, verify } from './worker.mjs'

const pair = () => {
  const { publicKey, privateKey } = generateKeyPairSync('ed25519')
  return [publicKey.export({ type: 'spki', format: 'der' }).toString('base64'), privateKey.export({ type: 'pkcs8', format: 'der' }).toString('base64')]
}
const [LICENSE_PUBLIC_KEY, LICENSE_PRIVATE_KEY] = pair()
const env = { LICENSE_PUBLIC_KEY, LICENSE_PRIVATE_KEY, STRIPE_KEY: 'rk_test_x', PRICES: 'price_m=monthly price_y=yearly' }
const now = Math.floor(Date.now() / 1000)
const END = now + 30 * 86400
const ID = 'cs_test_a1b2c3d4e5f6'
let subscription, session, status
beforeEach(() => {
  subscription = { id: 'sub_1', status: 'active', items: { data: [{ price: { id: 'price_m' }, current_period_end: END }] } }
  session = { status: 'complete', created: now - 60, subscription }
  status = 200
  globalThis.fetch = async (url, options) => {
    assert.equal(options.headers.Authorization, 'Bearer rk_test_x')
    const body = url.includes('/checkout/sessions/') ? session : subscription
    return new Response(JSON.stringify(body), { status: body ? status : 404 })
  }
})
const get = path => worker.fetch(new Request(`https://service${path}`), env)
const renew = body => worker.fetch(new Request('https://service/license/renew', { method: 'POST', body }), env)
const old = (fields = {}, key = LICENSE_PRIVATE_KEY) => sign({ version: 1, product: 'ratchet-ide', subscription: 'sub_1', plan: 'monthly', expires: now, ...fields }, key)

test('a payment gives a key that ends after the paid period', async () => {
  const answer = await get(`/license?session_id=${ID}`)
  assert.equal(answer.status, 200)
  assert.equal(answer.headers.get('Cache-Control'), 'no-store')
  assert.equal(answer.headers.get('Referrer-Policy'), 'no-referrer')
  const fields = await verify((await answer.text()).match(/<textarea[^>]*>([^<]+)</)[1], LICENSE_PUBLIC_KEY)
  assert.deepEqual(fields, { version: '1', product: 'ratchet-ide', subscription: 'sub_1', plan: 'monthly', expires: String(END + 14 * 86400) })
})
test('no key without a finished, recent payment for this product', async () => {
  for (const change of [() => session.status = 'open', () => session.created = now - 3 * 86400, () => session.subscription = null,
    () => subscription.items.data[0].price.id = 'price_other', () => subscription.status = 'canceled', () => subscription.status = 'incomplete', () => session = null]) {
    subscription = { id: 'sub_1', status: 'active', items: { data: [{ price: { id: 'price_m' }, current_period_end: END }] } }
    session = { status: 'complete', created: now - 60, subscription }
    change()
    assert.equal((await get(`/license?session_id=${ID}`)).status, 404, String(change))
  }
  for (const id of ['', 'cs_', '../subscriptions/sub_1', `${ID}?x=1`]) assert.equal((await get(`/license?session_id=${encodeURIComponent(id)}`)).status, 404)
})
test('an old key is renewed while the subscription is active', async () => {
  const answer = await renew(await old())
  assert.equal(answer.status, 200)
  assert.equal((await verify(await answer.text(), LICENSE_PUBLIC_KEY)).expires, String(END + 14 * 86400))
})
test('no renewal after the end, or with a key that is not ours', async () => {
  subscription.status = 'canceled'
  assert.equal((await renew(await old())).status, 402)
  subscription.status = 'active'
  assert.equal((await renew(await old({}, pair()[1]))).status, 400)
  assert.equal((await renew(await old({ product: 'other' }))).status, 400)
  assert.equal((await renew(await old({ subscription: '../customers' }))).status, 400)
  const [content, signature] = (await old()).split('.')
  assert.equal((await renew(`${content.slice(0, -2)}AA.${signature}`)).status, 400)
  for (const body of ['', 'x', 'a.b', 'a.b.c']) assert.equal((await renew(body)).status, 400)
  assert.equal((await renew('x'.repeat(3000))).status, 413)
})
test('trouble at Stripe is no "no", and other addresses are not found', async () => {
  status = 500
  console.error = () => {}
  assert.equal((await renew(await old())).status, 503)
  assert.equal((await get('/')).status, 404)
})
