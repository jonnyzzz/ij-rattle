// The cards of gift.html and of the page for each theorem. gifts.py puts the theorems into the pages, from proofs/src.
// The names of a gift are only in its link, behind the #: see gift-link.js. Browsers don't send that part, and analytics.js takes it off

import { pack, unpack } from './gift-link.js'
import { scene } from './gift-scenes.js'

// Where "Treat me to a coffee" leads: a payment link of Stripe where the customer chooses the amount. Everything about it stays hidden while this is empty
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
  tag($('card-to'), 'For', to)
  tag($('card-from'), 'From', from)
}

function tag(element, word, name) {
  const small = document.createElement('small')
  small.textContent = word
  element.replaceChildren(...name ? [small, ` ${name}`] : [])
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

// Instagram has no address for sharing. A phone's list of apps has it, and elsewhere the picture is saved
function instagram(url, then) {
  const button = document.createElement('button')
  Object.assign(button, { type: 'button', className: 'quiet', textContent: 'Instagram' })
  button.addEventListener('click', async () => {
    const copied = await copy(url), file = ready ?? await drawing
    if (!file) return say("Your browser couldn't draw the picture. Try another way.")
    then?.('instagram')
    const link = copied ? ' The link is copied: add it to your story or message.' : ''
    if (navigator.canShare?.({ files: [file] })) {
      say(`Pick Instagram in the list.${link}`)
      await wait(800)
      // Only the picture: Instagram may refuse one that comes with a text
      try {
        await navigator.share({ files: [file] })
        if (then) ask()
      } catch { /* Closed without sharing */ }
      return
    }
    const a = document.createElement('a')
    Object.assign(a, { href: URL.createObjectURL(file), download: file.name })
    a.click()
    setTimeout(() => URL.revokeObjectURL(a.href), 10000)
    await wait(900)
    say(`The picture is saved. Post it on Instagram.${link}`)
  })
  return button
}

function services(id, names, url, text, then) {
  $(id).replaceChildren(...names.map(name => {
    if (name === 'Instagram') return instagram(url, then)
    const a = document.createElement('a')
    Object.assign(a, { href: SERVICES[name](url, text), textContent: name, target: '_blank', rel: 'noopener noreferrer' })
    if (then) a.addEventListener('click', () => then(name.toLowerCase()))
    return a
  }))
}

const wait = time => new Promise(done => setTimeout(done, time))

// The picture of a card, with the names above it. It is drawn here in the browser, and goes only to the app that somebody picks
async function pictureOf(gift, to, from) {
  const picture = new Image()
  picture.src = `cards/${gift.slug}-${to || from ? 'plain' : 'you'}.png`
  await picture.decode()
  const strip = to || from ? 130 : 0, canvas = document.createElement('canvas'), paint = canvas.getContext('2d')
  canvas.width = picture.naturalWidth
  canvas.height = picture.naturalHeight + strip
  if (strip) {
    const style = getComputedStyle(card), color = name => style.getPropertyValue(name).trim()
    paint.fillStyle = color('--band-color')
    paint.fillRect(0, 0, canvas.width, strip)
    paint.textBaseline = 'middle'
    const put = (text, right) => {
      let size = 54, shown = [...text]
      const measure = () => {
        paint.font = `700 ${size}px ${getComputedStyle(document.body).fontFamily}`
        return paint.measureText(shown.join('')).width
      }
      while (measure() > 480 && size > 30) size -= 2
      while (measure() > 480) shown = [...shown.slice(0, -2), '…']
      const width = measure() + 48, x = right ? canvas.width - 80 - width : 80
      paint.fillStyle = color('--ink')
      paint.beginPath()
      paint.roundRect(x, 24, width, 82, 14)
      paint.fill()
      paint.fillStyle = color('--paper')
      paint.fillText(shown.join(''), x + 24, 67)
    }
    if (to) put(`For ${to}`, false)
    if (from) put(`From ${from}`, true)
  }
  paint.drawImage(picture, 0, strip)
  const blob = await new Promise(done => canvas.toBlob(done, 'image/png'))
  // iPhones show this name and no picture in their list of apps
  const name = to?.replace(/[^\p{L}\p{N} -]/gu, '').trim()
  return new File([blob], `A proof for ${name || 'you'}.png`, { type: 'image/png' })
}

// Drawn before anybody presses the button: browsers open the list of apps only right after a press
let ready = null, drawing = null
function prepare(gift, to, from) {
  ready = null
  const mine = drawing = pictureOf(gift, to, from).catch(() => null) // Without a picture, the link goes alone
  mine.then(file => {
    if (drawing !== mine) return
    URL.revokeObjectURL($('picture').src)
    $('picture').hidden = !file
    if (file) $('picture').src = URL.createObjectURL(file)
  })
  mine.then(file => { if (drawing === mine && file && navigator.canShare?.({ files: [file] })) ready = file })
}

async function copy(url) {
  try {
    await navigator.clipboard.writeText(url)
    return true
  } catch {
    return false
  }
}

let hiding
function say(text) {
  $('said').textContent = text
  $('said').classList.add('shown')
  clearTimeout(hiding)
  hiding = setTimeout(() => $('said').classList.remove('shown'), 7000)
}

// The phone's own list of apps, where there is one. The picture is what gets shared. The address is in the text, since many apps leave out a separate one next to a picture
function shares(id, values, then) {
  if (!navigator.share) return
  $(id).hidden = false
  $(id).addEventListener('click', async () => {
    const { text, url } = values(), copied = await copy(url)
    then?.()
    // Time to see the page behind the list. Not longer, or the browser forgets the press
    await wait(800)
    if (copied) say('The link is copied too, if the app leaves it out.')
    try {
      await navigator.share(ready ? { files: [ready], text: `${text} ${url}` } : { text, url })
      if (then) ask()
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

// A phone's list of apps covers the page, and other apps take people away from it. So this comes when they are back, and once
let away = false, asked = !SUPPORT
function ask() {
  if (asked) return
  asked = true
  $('said').classList.remove('shown')
  $('ask').hidden = false
  $('tip').classList.add('asked')
}
function answered() {
  asked = true
  $('ask').hidden = $('tip').hidden = true
}
document.addEventListener('visibilitychange', () => { if (away && !document.hidden) ask() })

function sent(how) {
  count(how)
  away = true
  $('tip').hidden = !SUPPORT
}

const calm = () => matchMedia('(prefers-reduced-motion: reduce)').matches

// Down to what is new on the page: below the buttons, where a phone doesn't show it
function reveal() {
  const target = $('tip').hidden ? $('copy') : $('tip')
  target.scrollIntoView({ behavior: calm() ? 'auto' : 'smooth', block: 'center' })
}

function preview() {
  const to = clean($('to').value), from = clean($('from').value)
  fill(chosen, to || '…', from || '…')
  $('look').href = $('link').value = link()
  services('send', ['WhatsApp', 'Telegram', 'Instagram', 'Email'], link(), TEXT, how => { sent(how); reveal() })
  $('said').classList.remove('shown')
  $('tip').hidden = true
  // The colors of the picture are those of the card, which draw() sets
  setTimeout(() => prepare(chosen, to, from))
}

function showMaker() {
  $('intro').hidden = $('make').hidden = false
  $('choices').querySelector('input').checked = true
  preview()
  draw(chosen, true)
  // A name on the card leads to its field
  card.classList.add('making')
  for (const [name, field] of [['card-to', 'to'], ['card-from', 'from']]) $(name).addEventListener('click', () => fillIn(field))
  // The names are far below the cards. The button shows as long as they are out of sight below
  new IntersectionObserver(([who]) => {
    $('jump').hidden = who.isIntersecting || who.boundingClientRect.top < 0
  }, { rootMargin: '0px 0px -120px' }).observe($('who'))
}

function fillIn(field) {
  $(field).focus({ preventScroll: true })
  $('who').scrollIntoView({ behavior: calm() ? 'auto' : 'smooth', block: 'start' })
}
$('jump').addEventListener('click', () => fillIn('to'))

function open(gift) {
  card.classList.replace('closed', 'opened')
  $('before').hidden = $('open-foot').hidden = true
  $('give-foot').hidden = false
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
  $('before').hidden = $('open-foot').hidden = $('foot').hidden = false
  $('give-foot').hidden = true
  $('after').hidden = true
  $('got-title').textContent = from ? `${from} gave you a proof` : 'Here is a proof for you'
  $('plain').textContent = $('meaning').textContent = gift.plain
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
  services('spread', ['WhatsApp', 'Telegram', 'Instagram', 'X', 'LinkedIn', 'Facebook'], publicLink(gift), gift.says)
  fill(gift, to, from)
  draw(gift, false)
  prepare(gift)
  if (!location.hash) open(gift)
  // For gifts.py --pictures: the open card alone, as wide as a messenger shows it. The plain one gets the names in pictureOf
  if (location.hash === '#picture-you' || location.hash === '#picture-plain') {
    document.body.classList.add('picture')
    if (location.hash === '#picture-you') $('card-to').textContent = 'For you'
    $('card').querySelector('.maker p').innerHTML = '<b class="read">Create your own card</b> Free, with no sign-up. Pick a theorem, add a name, send the link.'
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
  const copied = await copy(link())
  sent('copy')
  $('copy').textContent = copied ? 'Copied' : 'Copy the link'
  setTimeout(() => { $('copy').textContent = 'Copy the link' }, 4000)
  if (!copied) {
    $('link').focus()
    $('link').select()
    return say('Your browser didn\'t copy it. The link is selected: copy it from there.')
  }
  reveal()
  // After the page has moved, so that both can be read
  await wait(900)
  say('The link is copied. Now send it to your friend.')
})
$('link').addEventListener('focus', () => $('link').select())

shares('share', () => ({ text: TEXT, url: link() }), () => {
  sent('share')
  reveal()
})
shares('show', () => {
  const gift = gifts.find(gift => gift.slug === page.dataset.gift)
  return { text: gift.says, url: publicLink(gift) }
})

$('no-tip').addEventListener('click', answered)
$('no-ask').addEventListener('click', answered)

const unwrap = () => {
  open(gifts.find(gift => gift.slug === page.dataset.gift))
  $('message').tabIndex = -1
  $('message').focus({ preventScroll: true })
  // On a phone, what it means is below the picture, and behind the buttons at the foot
  if ($('meaning').checkVisibility?.()) $('meaning').scrollIntoView({ block: 'nearest', behavior: 'smooth' })
}
$('open').addEventListener('click', unwrap)
$('open-too').addEventListener('click', unwrap)
$('open-foot').addEventListener('click', unwrap)

// A tap on the picture opens the card, and later plays the picture again
$('play').addEventListener('click', () => {
  if (card.classList.contains('closed')) unwrap()
  else draw({ picture: card.dataset.picture }, true)
})

if (SUPPORT) {
  document.querySelectorAll('[data-support]').forEach(a => { 
    a.href = SUPPORT
    a.hidden = false
    a.addEventListener('click', answered)
  })
}

function show() {
  const gift = gifts.find(gift => gift.slug === page.dataset.gift)
  if (gift) showGift(gift)
  else showMaker()
}

card.hidden = false
addEventListener('hashchange', show)
show()
