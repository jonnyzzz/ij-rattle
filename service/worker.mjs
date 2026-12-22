// The license service of Ratchet IDE, a Cloudflare Worker. See README.md.
//
//   GET  /license?session_id=cs_…   Stripe leads here after a payment. Shows the license key
//   POST /license/renew             The IDE sends its key, and gets one with a later end while the subscription is active
//
// It stores nothing. Stripe knows who has paid, and the signature shows that a key is ours.

const DAY = 86400
// The IDE renews a key before its end, so a few days without a network or this service don't matter
const GRACE = 14 * DAY
const ACTIVE = new Set(['active', 'trialing', 'past_due'])

const text = new TextEncoder()
const toBase64Url = bytes => btoa(String.fromCharCode(...new Uint8Array(bytes))).replace(/\+/g, '-').replace(/\//g, '_').replace(/=+$/, '')
const fromBase64 = value => Uint8Array.from(atob(value.replace(/-/g, '+').replace(/_/g, '/')), c => c.charCodeAt(0))

export async function sign(fields, privateKey) {
  const content = text.encode(Object.entries(fields).map(([name, value]) => `${name}=${value}`).join('\n'))
  const key = await crypto.subtle.importKey('pkcs8', fromBase64(privateKey), 'Ed25519', false, ['sign'])
  return `${toBase64Url(content)}.${toBase64Url(await crypto.subtle.sign('Ed25519', key, content))}`
}

export async function verify(license, publicKey) {
  try {
    const [content, signature, more] = license.trim().split('.')
    if (more !== undefined) return null
    const key = await crypto.subtle.importKey('spki', fromBase64(publicKey), 'Ed25519', false, ['verify'])
    if (!await crypto.subtle.verify('Ed25519', key, fromBase64(signature), fromBase64(content))) return null
    const fields = Object.fromEntries(new TextDecoder().decode(fromBase64(content)).split('\n').map(line => {
      const at = line.indexOf('=')
      return [line.slice(0, at), line.slice(at + 1)]
    }))
    return fields.product === 'ratchet-ide' ? fields : null
  } catch { return null }
}

async function stripe(path, env) {
  const answer = await fetch(`https://api.stripe.com/v1/${path}`, { headers: { Authorization: `Bearer ${env.STRIPE_KEY}` } })
  if (answer.status === 404) return null
  if (!answer.ok) throw new Error(`Stripe has answered ${answer.status}`)
  return answer.json()
}

// The account sells other things too, so only the prices in PRICES count: "price_1=monthly price_2=yearly"
async function licenseFor(subscription, env) {
  const plans = Object.fromEntries(env.PRICES.split(/\s+/).filter(Boolean).map(entry => entry.split('=')))
  const item = subscription?.items?.data?.find(item => plans[item.price.id])
  if (!item || !ACTIVE.has(subscription.status)) return null
  const end = item.current_period_end ?? subscription.current_period_end
  return sign({ version: 1, product: 'ratchet-ide', subscription: subscription.id, plan: plans[item.price.id], expires: end + GRACE }, env.LICENSE_PRIVATE_KEY)
}

const HEADERS = {
  'Cache-Control': 'no-store', 'Referrer-Policy': 'no-referrer', 'X-Content-Type-Options': 'nosniff', 'X-Robots-Tag': 'noindex',
  'Content-Security-Policy': "default-src 'none'; style-src 'unsafe-inline'; frame-ancestors 'none'",
}
const plain = (body, status = 200) => new Response(body, { status, headers: { ...HEADERS, 'Content-Type': 'text/plain; charset=utf-8' } })
// What comes into the page is ours: a key of the characters A-Z a-z 0-9 - _ . and fixed texts
const page = (title, body, status = 200) => new Response(`<!DOCTYPE html><html lang="en"><meta charset="utf-8">
<meta name="viewport" content="width=device-width"><title>${title}</title>
<style>body{font:17px/1.6 system-ui;max-width:42rem;margin:3rem auto;padding:0 1rem}textarea{width:100%;font:14px/1.5 monospace}</style>
<h1>${title}</h1>${body}</html>`, { status, headers: { ...HEADERS, 'Content-Type': 'text/html; charset=utf-8' } })

async function afterPayment(url, env, now) {
  const id = url.searchParams.get('session_id') ?? ''
  const sorry = page('This link doesn’t work', '<p>It works for one day after a payment. Reply to your receipt if you need your key.</p>', 404)
  if (!/^cs_[A-Za-z0-9_]{10,200}$/.test(id)) return sorry
  const session = await stripe(`checkout/sessions/${id}?expand[]=subscription`, env)
  // The address works like a password, so it doesn't work for long
  if (!session || session.status !== 'complete' || now - session.created > 2 * DAY) return sorry
  const license = await licenseFor(session.subscription, env)
  if (!license) return sorry
  return page('Thank you for supporting Ratchet IDE', `<p>This is your license key. Save it now.</p>
<textarea readonly rows="5">${license}</textarea>
<p>In the IDE, open <b>Help | Ratchet IDE Subscription and Privacy…</b> and paste it. It renews itself while you are subscribed.</p>`)
}

async function renew(request, env) {
  const body = await request.text()
  if (body.length > 2000) return plain('Too long', 413)
  const fields = await verify(body, env.LICENSE_PUBLIC_KEY)
  if (!fields || !/^sub_[A-Za-z0-9]+$/.test(fields.subscription)) return plain('Not a license key', 400)
  const license = await licenseFor(await stripe(`subscriptions/${fields.subscription}`, env), env)
  return license ? plain(license) : plain('The subscription isn’t active', 402)
}

export default {
  async fetch(request, env) {
    const url = new URL(request.url)
    try {
      if (request.method === 'GET' && url.pathname === '/license') return await afterPayment(url, env, Date.now() / 1000)
      if (request.method === 'POST' && url.pathname === '/license/renew') return await renew(request, env)
    } catch (e) {
      // Without the address of the request, which may have the ID of a payment
      console.error(e.message)
      return plain('Please try again later', 503)
    }
    return plain('Not found', 404)
  },
}
