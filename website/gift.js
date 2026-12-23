// The cards of gift.html and of the page for each theorem. gifts.py puts the theorems into the pages, from proofs/src.
// The names of a gift are only in its link, behind the #: see gift-link.js. Browsers don't send that part, and analytics.js takes it off

import { pack, unpack } from './gift-link.js'
import { scene } from './gift-scenes.js'

// Where "Support the author" leads: a payment link of Stripe where the customer chooses the amount. Everything about it stays hidden while this is empty
const SUPPORT = 'https://buy.stripe.com/7sYbJ21sDddO25n1AZaZi0b'

const $ = id => document.getElementById(id)
const gifts = JSON.parse($('gifts').textContent)
const page = document.querySelector('.gift'), card = $('card'), svg = $('scene')
let chosen = gifts[0]

function draw(gift, open) {
  svg.innerHTML = scene(gift.picture)
  svg.classList.remove('after')
  card.dataset.picture = gift.picture
  if (open) move()
}

function move() {
  svg.getBoundingClientRect() // The browser has to see the picture as it was before, or it doesn't move it
  svg.classList.add('after')
}

// Code in the colors of the plugin
function showCode(element, parts) {
  element.replaceChildren(...parts.map(([color, text]) => {
    const part = document.createElement('span')
    part.className = color
    part.textContent = text
    return part
  }))
}

const fileName = gift => gift.file.split('/').pop()

function fill(gift, to, from) {
  showCode($('theorem'), gift.statement)
  card.style.setProperty('--length', [...gift.theorem].length)
  page.style.setProperty('--widest', Math.max(...gift.proof.split('\n').map(line => [...line].length)))
  $('card-file').textContent = fileName(gift)
  $('card-proof').href = gift.file
  $('message').textContent = gift.says
  $('card-to').textContent = to ? `For ${to}` : ''
  $('card-from').textContent = from ? `From ${from}` : ''
}

const clean = name => (name ?? '').replace(/\s+/g, ' ').trim().slice(0, 40)

function link() {
  const to = clean($('to').value), from = clean($('from').value)
  return new URL(`gift-${chosen.slug}.html#${to || from ? pack(chosen.slug, to, from) : 'gift'}`, location.href).href
}

// Only links: nothing of these services is on the page, and they get the link when somebody follows one
const SERVICES = {
  WhatsApp: (url, text) => `https://wa.me/?${query({ text: `${text} ${url}` })}`,
  Telegram: (url, text) => `https://t.me/share/url?${query({ url, text })}`,
  Email: (url, text) => `mailto:?${query({ subject: text, body: url })}`,
  X: (url, text) => `https://x.com/intent/post?${query({ url, text })}`,
  LinkedIn: url => `https://www.linkedin.com/sharing/share-offsite/?${query({ url })}`,
  Facebook: url => `https://www.facebook.com/sharer/sharer.php?${query({ u: url })}`,
}
const query = values => Object.entries(values).map(([key, value]) => `${key}=${encodeURIComponent(value)}`).join('&')

function services(id, names, url, text, then) {
  $(id).replaceChildren(...names.map(name => {
    const a = document.createElement('a')
    Object.assign(a, { href: SERVICES[name](url, text), textContent: name, target: '_blank', rel: 'noopener noreferrer' })
    if (then) a.addEventListener('click', () => then(name.toLowerCase()))
    return a
  }))
}

// The phone's own list of apps, where there is one
function shares(id, values, then) {
  if (!navigator.share) return
  $(id).hidden = false
  $(id).addEventListener('click', async () => {
    try {
      await navigator.share(values())
      then?.()
    } catch { /* Closed without sharing */ }
  })
}

// Tells analytics.js that a card was made: with which theorem and how, and never the names. The same card counts once
const made = new Set()
function count(how) {
  if (made.has(link())) return
  made.add(link())
  document.dispatchEvent(new CustomEvent('gift-card-created', { detail: { theorem: chosen.slug, how } }))
}

// The words that come with a link. No advertising: see "Decisions" in docs/development.md
const TEXT = 'I have a proof for you.'
const publicLink = gift => new URL(`gift-${gift.slug}.html`, location.href).href

function sent(how) {
  count(how)
  $('tip').hidden = !SUPPORT
}

function preview() {
  fill(chosen, clean($('to').value) || '…', clean($('from').value))
  $('look').href = $('link').value = link()
  services('send', ['WhatsApp', 'Telegram', 'Email'], link(), TEXT, sent)
  $('said').textContent = ''
  $('tip').hidden = true
}

function showMaker() {
  $('intro').hidden = $('make').hidden = false
  $('choices').querySelector('input').checked = true
  preview()
  draw(chosen, true)
}

function open(gift) {
  card.classList.replace('closed', 'opened')
  $('after').hidden = false
  move()
}

// Without anything behind the #, the page is about the theorem, and the card is open
function showGift(gift) {
  const [to, from] = (unpack(gift.slug, location.hash.slice(1)) ?? []).map(clean)
  page.classList.add('received')
  card.classList.remove('opened')
  card.classList.add('closed')
  $('got').hidden = false
  $('after').hidden = true
  $('got-title').textContent = from ? `${from} gave you a proof` : 'Here is a proof for you'
  $('plain').textContent = gift.plain
  showCode($('proof'), gift.parts)
  $('file-name').textContent = fileName(gift)
  $('file').href = gift.file
  if (gift.by) {
    const name = document.createElement('a')
    Object.assign(name, { href: `https://github.com/${gift.by}`, textContent: gift.by })
    $('author').replaceChildren('This theorem comes from ', name, '.')
    $('author').hidden = false
  }
  // For everybody, so without the names
  services('spread', ['WhatsApp', 'Telegram', 'X', 'LinkedIn', 'Facebook'], publicLink(gift), gift.says)
  fill(gift, to, from)
  draw(gift, false)
  if (!location.hash) open(gift)
  // For gifts.py --pictures: the open card alone, as wide as a messenger shows it
  if (location.hash === '#picture') {
    document.body.classList.add('picture')
    open(gift)
  }
}

$('choices').append(...gifts.map(gift => {
  const row = document.createElement('div'), label = document.createElement('label'), input = document.createElement('input')
  const says = document.createElement('span'), theorem = document.createElement('code'), proof = document.createElement('a')
  const small = document.createElementNS('http://www.w3.org/2000/svg', 'svg')
  small.setAttribute('viewBox', '0 0 480 360')
  small.setAttribute('aria-hidden', 'true')
  small.setAttribute('class', 'scene small after')
  small.dataset.picture = gift.picture
  small.innerHTML = scene(gift.picture)
  row.className = 'choice'
  Object.assign(input, { type: 'radio', name: 'gift', value: gift.slug })
  Object.assign(proof, { href: gift.file, textContent: 'Proof', ariaLabel: `Proof of ${gift.theorem}` })
  says.textContent = gift.says
  theorem.textContent = gift.theorem
  input.addEventListener('change', () => { chosen = gift; preview(); draw(gift, true) })
  label.append(input, small, says, theorem)
  row.append(label, proof)
  return row
}))

$('to').addEventListener('input', preview)
$('from').addEventListener('input', preview)

$('copy').addEventListener('click', async () => {
  try {
    await navigator.clipboard.writeText(link())
    $('said').textContent = 'Copied. Now send it to your friend.'
  } catch {
    $('said').textContent = 'Copy the link below, and send it to your friend.'
    $('link').select()
  }
  sent('copy')
})
$('link').addEventListener('focus', () => $('link').select())

shares('share', () => ({ text: TEXT, url: link() }), () => sent('share'))
shares('show', () => {
  const gift = gifts.find(gift => gift.slug === page.dataset.gift)
  return { text: gift.says, url: publicLink(gift) }
})

$('no-tip').addEventListener('click', () => { $('tip').hidden = true })

const unwrap = () => {
  open(gifts.find(gift => gift.slug === page.dataset.gift))
  $('message').tabIndex = -1
  $('message').focus({ preventScroll: true })
}
$('open').addEventListener('click', unwrap)

// A tap on the picture opens the card, and later plays the picture again
$('play').addEventListener('click', () => {
  if (card.classList.contains('closed')) unwrap()
  else draw({ picture: card.dataset.picture }, true)
})

if (SUPPORT) {
  document.querySelectorAll('[data-support]').forEach(a => { a.href = SUPPORT })
  $('thank').hidden = false
}

function show() {
  const gift = gifts.find(gift => gift.slug === page.dataset.gift)
  if (gift) showGift(gift)
  else showMaker()
}

card.hidden = false
addEventListener('hashchange', show)
show()
