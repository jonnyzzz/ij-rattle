// The pictures on the gift cards. Each acts out its theorem: it is drawn as it is before the card is opened, and gift.css moves it when the picture gets the class "after".
// All are 480 by 360, on the color of their card. What goes on to the left of that is for the wide pictures in messengers

let count = 0
const range = n => Array.from({ length: n }, (_, i) => i)
// The same "random" numbers each time, so that a picture always looks the same
const noise = i => { const x = Math.sin(i * 127.1 + 11.7) * 43758.5453; return x - Math.floor(x) }
const at = (x, y, inner, more = '') => `<g transform="translate(${x} ${y})" ${more}>${inner}</g>`
const vars = values => `style="${Object.entries(values).map(([key, value]) => `--${key}:${value}`).join(';')}"`

// n < suc n: each doll is bigger than the one before, and there is always a next one
function dolls() {
  const flower = color => range(6).map(i => `<ellipse cx="0" cy="-9" rx="5.5" ry="8" fill="${color}" transform="rotate(${i * 60})"/>`).join('') + '<circle r="5" fill="#ffd23f"/>'
  const doll = (dress, scarf, petals) => `
    <path d="M-38 0C-60-38-54-80-32-94-46-134-24-162 0-162S46-134 32-94C54-80 60-38 38 0Z" fill="${scarf}"/>
    <path d="M-38 0C-60-38-54-80-32-94-14-84 14-84 32-94 54-80 60-38 38 0Z" fill="${dress}"/>
    <path d="M-44-12H44L38 0H-38Z" fill="${scarf}"/>
    ${range(5).map(i => `<circle cx="${-30 + 15 * i}" cy="-6" r="2.6" fill="#fff4dc"/>`).join('')}
    <circle cy="-122" r="25" fill="#ffe1c4"/>
    <path d="M-25-122C-26-150 0-152 0-140 0-152 26-150 25-122 18-138 6-140 0-140S-18-138-25-122Z" fill="#4a1f1a"/>
    <g class="eyes" fill="#2a1030"><circle cx="-9" cy="-120" r="3.1"/><circle cx="9" cy="-120" r="3.1"/></g>
    <circle cx="-15" cy="-111" r="4.6" fill="#ff8d8d"/><circle cx="15" cy="-111" r="4.6" fill="#ff8d8d"/>
    <path d="M-5-109Q0-104 5-109" fill="none" stroke="#c21f3a" stroke-width="2.6" stroke-linecap="round"/>
    <path d="M0-92-15-80-9-97ZM0-92 15-80 9-97Z" fill="${scarf}" stroke="${dress}" stroke-width="1.5"/>
    <ellipse cy="-47" rx="25" ry="28" fill="#fff4dc"/>${at(0, -47, flower(petals))}
    ${at(-10, -30, `<path d="M0 0Q8-6 10-16M20 0Q12-6 10-16" stroke="#1f8a5b" stroke-width="3" fill="none" stroke-linecap="round"/>`)}`
  const row = [[38, .46, '#1f4fd8', '#ffb81c', '#ff5d8f'], [92, .62, '#ff7a1a', '#0f8f83', '#1f4fd8'], [160, .82, '#0f8f83', '#ff9ec7', '#ff7a1a'], [246, 1.06, '#ffb81c', '#1f4fd8', '#d7263d']]
  const rays = range(16).map(i => `<path d="M340 330 L${340 + 900 * Math.cos(i * Math.PI / 8)} ${330 + 900 * Math.sin(i * Math.PI / 8)} L${340 + 900 * Math.cos((i + .5) * Math.PI / 8)} ${330 + 900 * Math.sin((i + .5) * Math.PI / 8)}Z"/>`).join('')
  const outline = 'M-38 0C-60-38-54-80-32-94-46-134-24-162 0-162S46-134 32-94C54-80 60-38 38 0Z'
  return `<g class="rays" fill="#e8434f">${rays}</g>
    ${at(366, 334, `<path d="${outline}" transform="scale(1.94)" fill="#a5152b"/>`)}
    <g class="next">${at(366, 334, `<g transform="scale(1.94)">${doll('#5b2a9d', '#ff4fa0', '#ff7a1a')}</g>`)}</g>
    ${row.map(([x, scale, ...colors], i) => at(x, 338, `<g class="hop" ${vars({ i })}><g transform="scale(${scale})">${doll(...colors)}</g></g>`)).join('')}
    <path d="M-500 336H480V361H-500Z" fill="#a5152b"/>`
}

// reverse (reverse xs) ≡ xs: a snow globe that stands on its head, until somebody turns it again
function globe() {
  const id = `globe-${++count}`
  const pine = (x, y, s, color) => at(x, y, `<g transform="scale(${s})"><path d="M-5 0H5V-14H-5Z" fill="#7b3f24"/><path d="M0-86 22-52H12L30-30H18L36-10H-36L-18-30H-30L-12-52H-22Z" fill="${color}"/><path d="M0-86 11-69Q0-62-11-69ZM-30-30-18-30-8-42Q-4-32 6-34L-12-52ZM36-10H-36L-24-23Q-6-10 10-20T30-17Z" fill="#fff"/></g>`)
  const flakes = range(46).map(i => {
    const x = 128 + 224 * noise(i), depth = Math.sqrt(Math.max(0, 126 ** 2 - (x - 240) ** 2))
    return `<circle class="flake" r="${2 + 2.6 * noise(i + 90)}" ${vars({
      x: `${x}px`, up: `${165 - depth * (.8 + .16 * noise(i + 50))}px`, down: `${165 + depth * .5}px`, drift: `${40 * noise(i + 30) - 20}px`,
      time: `${3 + 3 * noise(i + 70)}s`, wait: `${.5 + 2.5 * noise(i + 10)}s`,
    })}/>`
  }).join('')
  const stars = range(26).map(i => `<path class="star" ${vars({ i: i % 5 })} transform="translate(${480 * noise(i + 200)} ${350 * noise(i + 300)}) scale(${.5 + noise(i + 400)})" d="M0-7 1.6-1.6 7 0 1.6 1.6 0 7-1.6 1.6-7 0-1.6-1.6Z"/>`).join('')
  return `<g fill="#8ea2ff">${stars}</g>
    <g class="turn">
      <clipPath id="${id}"><circle cx="240" cy="165" r="128"/></clipPath>
      <circle cx="240" cy="165" r="134" fill="#dfe8ff"/>
      <g clip-path="url(#${id})">
        <path d="M100 20H380V310H100Z" fill="#ff7f6e"/><path d="M100 20H380V120Q240 170 100 120Z" fill="#ff5a7a"/><circle cx="300" cy="92" r="26" fill="#ffe08a"/>
        <path d="M90 214Q170 170 250 206T400 196V310H90Z" fill="#c9d8ff"/>
        ${pine(158, 226, .95, '#0f7a5f')}${pine(332, 224, 1.15, '#0b6350')}${pine(296, 220, .7, '#159273')}
        <path d="M196 236V178L238 142 280 178V236Z" fill="#ffd23f"/><path d="M184 184 238 136 292 184 283 193 238 153 193 193Z" fill="#fff"/>
        <path d="M258 146V128H272V160Z" fill="#c2342f"/><path d="M228 236V204A10 10 0 0 1 248 204V236Z" fill="#8c2f39"/>
        <g class="glow" fill="#fff6c8"><path d="M204 196H220V214H204ZM256 196H272V214H256Z"/></g>
        <path d="M90 236Q180 216 250 234T400 226V310H90Z" fill="#fff"/>
        ${at(186, 258, '<circle r="15" fill="#eef3ff"/><circle cy="-21" r="11" fill="#eef3ff"/><circle cx="-4" cy="-23" r="1.7"/><circle cx="4" cy="-23" r="1.7"/><path d="M0-20 12-17 0-16Z" fill="#ff7a1a"/><path d="M-11-29H11V-32H7V-43H-7V-32H-11Z" fill="#1b1f4b"/><path d="M-10-12H10V-8H4V2H-1V-8H-10Z" fill="#d7263d"/>')}
        <g fill="#fff">${flakes}</g>
      </g>
      <path d="M150 88Q176 50 218 42" fill="none" stroke="#fff" stroke-width="9" stroke-linecap="round" opacity=".75"/>
      <path d="M160 280H320L340 332H140Z" fill="#8c2f39"/><path d="M152 274H328A8 8 0 0 1 328 292H152A8 8 0 0 1 152 274Z" fill="#ffb81c"/><path d="M134 326H346A6 6 0 0 1 346 340H134A6 6 0 0 1 134 326Z" fill="#ffb81c"/>
      <path d="M206 302H274V318H206Z" fill="#ffb81c"/>
    </g>`
}

// a + b ≡ b + a: two friends who both hesitate, and then change places
function birds() {
  const wire = x => Math.max(262, 292 + 26 * (1 - ((x - 240) / 240) ** 2))
  const colors = ['#ff3d68', '#1f4fd8', '#0f9d6e', '#ff7a1a', '#8a3ffc']
  const bulbs = range(12).map(i => {
    const x = 20 + 40 * i
    return at(x, wire(x), `<path d="M-4 0H4V8H-4Z" fill="#2a2350"/><path class="bulb" ${vars({ i: i % 4 })} d="M-6 7H6Q14 22 0 34-14 22-6 7Z" fill="${colors[i % 5]}"/>`)
  }).join('')
  const bubble = (heart) => `<g class="bubble"><path d="M-34-30A16 16 0 0 1-18-46H18A16 16 0 0 1 34-30V-20A16 16 0 0 1 18-4H4L-8 10-8-4H-18A16 16 0 0 1-34-20Z" fill="#fff"/>
    <g class="typing" fill="#2a2350">${range(3).map(i => `<circle ${vars({ i })} cx="${-15 + 15 * i}" cy="-25" r="4.5"/>`).join('')}</g>
    <path class="heart" d="M0-9C-22-24-14-41-1-33 0-32 0-32 1-33 14-41 22-24 0-9Z" fill="${heart}"/></g>`
  const round = `<path d="M-44-34-104-14-98-34-108-48Z" fill="#101a6b"/><path d="M-8 0V-16M14 0V-16" stroke="#ff7a1a" stroke-width="5" stroke-linecap="round"/>
    <path d="M-62-52C-62-104-20-132 18-128 58-124 74-88 66-54 58-20 20-10-6-10-40-10-62-24-62-52Z" fill="#1f3fd1"/><path d="M4-12C40-14 62-30 66-56 44-66 10-52 4-12Z" fill="#ffe1c4"/>
    <path class="wing" d="M-50-64C-20-84 14-70 12-46-8-22-44-28-50-64Z" fill="#101a6b"/><path d="M66-88 94-76 64-66Z" fill="#ff7a1a"/>
    <circle cx="38" cy="-90" r="12" fill="#fff"/><circle class="eyes" cx="42" cy="-89" r="6" fill="#161238"/><circle cx="26" cy="-68" r="7" fill="#ff8db4"/>
    <path d="M-22-116C-20-160 48-166 56-110Z" fill="#ff3d68"/><path d="M-28-118Q18-136 62-108L58-96Q16-122-26-105Z" fill="#fff"/><circle cx="18" cy="-158" r="12" fill="#fff"/>`
  const slim = `<path d="M-26-40-76-6-60-36Z" fill="#b3123c"/><path d="M-6 0V-18M10 0V-18" stroke="#2a2350" stroke-width="5" stroke-linecap="round"/>
    <path d="M-40-54C-44-96-18-104-12-126-6-156 44-154 46-120 48-90 46-14 4-14-22-14-38-30-40-54Z" fill="#ff3d68"/><path d="M8-14C40-20 46-62 44-88 18-80 2-50 8-14Z" fill="#ffd0dc"/>
    <path class="wing" d="M-32-70C-8-84 14-66 8-44-12-26-32-38-32-70Z" fill="#b3123c"/><path d="M44-128 72-117 45-108Z" fill="#ffb81c" stroke="#2a2350" stroke-width="1.5"/>
    <circle cx="24" cy="-126" r="10" fill="#fff"/><circle class="eyes" cx="28" cy="-125" r="5" fill="#161238"/><circle cx="16" cy="-108" r="6" fill="#ff8db4"/>
    <path d="M8-146Q-6-172 6-180 10-164 16-160 16-180 32-184 24-166 28-148Z" fill="#b3123c"/><path d="M-20-98Q14-84 47-98V-84Q14-68-26-84Z" fill="#0f9d6e"/><path d="M-22-92-44-60-30-54-12-84Z" fill="#0b7a55"/>`
  const cloud = (x, y, s) => at(x, y, `<path transform="scale(${s})" d="M-60 0A20 20 0 0 1-44-32 30 30 0 0 1 10-44 26 26 0 0 1 52-26 16 16 0 0 1 60 0Z" fill="#fff2c4"/>`)
  return `<circle cx="240" cy="190" r="150" fill="#ffd561"/>${cloud(74, 74, .9)}${cloud(420, 118, .7)}${cloud(270, 52, .5)}
    <path d="M-10 290Q240 346 490 290" fill="none" stroke="#2a2350" stroke-width="5"/>${bulbs}
    <g class="bird first"><g class="leap"><g class="face-away">${round}</g>${at(-4, -176, bubble('#ff3d68'))}</g></g>
    <g class="bird second"><g class="leap"><g class="face-away">${slim}</g>${at(16, -194, bubble('#1f3fd1'))}</g></g>`
}

// you ≡ you: whoever looks into the mirror sees exactly the same
function mirror() {
  const fur = range(44).map(i => {
    const angle = i / 44 * 2 * Math.PI, far = i % 2 ? 1 : .87 + .03 * noise(i)
    return `${(Math.cos(angle) * 72 * far).toFixed(1)} ${(Math.sin(angle) * 90 * far - 92).toFixed(1)}`
  }).join('L')
  const eye = (x, y, r, look) => `<circle cx="${x}" cy="${y}" r="${r}" fill="#fff"/><g class="eyes"><circle cx="${x + look}" cy="${y + 1}" r="${r * .52}" fill="#160b22"/><circle cx="${x + look + r * .2}" cy="${y - r * .2}" r="${r * .17}" fill="#fff"/></g>`
  const monster = `<path d="M-40-10V2H-58Q-62-12-40-18ZM40-10V2H58Q62-12 40-18Z" fill="#c2420a"/>
    <path d="M70-150Q110-178 98-120 90-108 66-118ZM-70-150Q-110-178-98-120-90-108-66-118Z" fill="#ff7a1a"/><path d="M76-144Q98-158 92-124 86-116 72-124ZM-76-144Q-98-158-92-124-86-116-72-124Z" fill="#ffd0b0"/>
    <g class="wave"><path d="M56-74Q98-78 104-116" fill="none" stroke="#ff7a1a" stroke-width="19" stroke-linecap="round"/><circle cx="105" cy="-122" r="14" fill="#ff7a1a"/></g>
    <path d="M-56-74Q-92-60-84-28" fill="none" stroke="#ff7a1a" stroke-width="19" stroke-linecap="round"/>
    <path d="M-9-172 6-240 20-170Z" fill="#fff"/><path d="M-6-186 17-192 19-182-8-174ZM-2-206 13-212 15-202-4-194ZM2-224 9-229 11-220 0-214Z" fill="#1fb5c9"/>
    <path d="M${fur}Z" fill="#ff7a1a"/>
    <path d="M-68-72Q0-50 68-72 74-30 46-12 0 2-46-12-74-30-68-72Z" fill="#0f8f9e"/><path d="M-62-52l12 9 12-7 13 10 12-8 13 9 13-9 12 8 13-10 12 7 12-9 1 12-13 9-12-7-13 10-12-8-13 9-13-9-12 8-13-10-12 7-13-9Z" fill="#fff"/><path d="M-58-24Q0-4 58-24L50-14Q0 6-50-14Z" fill="#fff"/>
    ${eye(-34, -122, 17, 3)}${eye(34, -122, 17, 3)}${eye(0, -140, 20, 4)}
    <path d="M-24-96Q0-68 24-96Z" fill="#4a0f35"/><path d="M-3-95H9V-85H-3Z" fill="#fff"/><path d="M-10-82Q0-88 10-82 0-76-10-82Z" fill="#ff5d8f"/>
    <circle cx="-48" cy="-98" r="8" fill="#ff4f7b"/><circle cx="48" cy="-98" r="8" fill="#ff4f7b"/>`
  const id = `mirror-${++count}`
  const paper = range(35).map(i => at(24 + 72 * (i % 7) + (Math.floor(i / 7) % 2 ? 36 : 0), 20 + 62 * Math.floor(i / 7), '<path d="M0-11Q4-4 11 0 4 4 0 11-4 4-11 0-4-4 0-11Z"/>')).join('')
  const hearts = range(7).map(i => `<path class="float" ${vars({ i, x: `${206 + 12 * (i % 4)}px`, y: `${150 - 14 * (i % 3)}px` })} d="M0 8C-20-6-12-20-1-13 0-12 0-12 1-13 12-20 20-6 0 8Z" fill="${i % 2 ? '#d7263d' : '#fff'}"/>`).join('')
  return `<g fill="#ff7eae">${paper}</g><path d="M-500 318H480V361H-500Z" fill="#8f1d5a"/><ellipse cx="122" cy="332" rx="86" ry="12" fill="#6d1244"/><ellipse cx="350" cy="336" rx="104" ry="13" fill="#6d1244"/>
    <path d="M276 338 296 290H404L424 338H404L392 312H308L296 338Z" fill="#b86a00"/>
    <ellipse cx="350" cy="178" rx="116" ry="154" fill="#ffb81c"/><ellipse cx="350" cy="178" rx="106" ry="144" fill="#b86a00"/>
    ${range(24).map(i => `<circle cx="${350 + 111 * Math.cos(i * Math.PI / 12)}" cy="${178 + 149 * Math.sin(i * Math.PI / 12)}" r="6" fill="#ffe08a"/>`).join('')}
    <clipPath id="${id}"><ellipse cx="350" cy="178" rx="100" ry="138"/></clipPath>
    <g clip-path="url(#${id})"><path d="M240 30H460V330H240Z" fill="#c9f0ff"/><path d="M240 296H460V330H240Z" fill="#8fb8d8"/>${at(350, 306, `<g transform="scale(-1 1)">${monster}</g>`)}
      <path d="M262 250 372 40H396L286 280ZM310 300 420 90H430L322 312Z" fill="#fff" opacity=".35"/></g>
    ${at(122, 330, monster)}${hearts}
    <g class="cloth"><path d="M350 8C290 8 232 70 228 170L214 330Q232 344 250 328 268 346 288 330 308 348 330 331 350 348 372 331 392 348 412 330 432 346 450 328 468 344 486 330L472 170C468 70 410 8 350 8Z" fill="#5b2a9d"/>
      <path d="M330 24Q276 120 288 326M372 24Q424 130 410 326M350 14Q344 160 350 334M292 56Q246 150 250 324M410 58Q452 150 450 324" fill="none" stroke="#43187d" stroke-width="7" stroke-linecap="round"/><path d="M318 14Q350-6 382 14L376 32Q350 18 324 32Z" fill="#ffd23f"/></g>`
}

// Perm (sort xs) xs: the same five, first anyhow, then in order
function stockings() {
  const ears = {
    mouse: ['#b9b4c9', '<circle cx="-15" cy="-26" r="11"/><circle cx="15" cy="-26" r="11"/><g fill="#ffc2d6"><circle cx="-15" cy="-26" r="6"/><circle cx="15" cy="-26" r="6"/></g>'],
    cat: ['#ff9a3d', '<path d="M-19-14-19-40-3-28ZM19-14 19-40 3-28Z"/><path d="M-15-22-15-33-8-28ZM15-22 15-33 8-28Z" fill="#ffd9c0"/>'],
    rabbit: ['#fff4ea', '<ellipse cx="-9" cy="-42" rx="7" ry="22"/><ellipse cx="9" cy="-42" rx="7" ry="22"/><ellipse cx="-9" cy="-42" rx="3" ry="15" fill="#ffc2d6"/><ellipse cx="9" cy="-42" rx="3" ry="15" fill="#ffc2d6"/>'],
    bear: ['#9a5b34', '<circle cx="-16" cy="-24" r="9"/><circle cx="16" cy="-24" r="9"/><circle cx="-16" cy="-24" r="4.5" fill="#e2b08a"/><circle cx="16" cy="-24" r="4.5" fill="#e2b08a"/>'],
    owl: ['#6c7fe8', '<path d="M-20-10-22-36-5-26ZM20-10 22-36 5-26Z"/>'],
  }
  const head = kind => {
    const [color, more] = ears[kind]
    return `<g class="peek" fill="${color}">${more}<circle cy="-10" r="21"/>${kind === 'owl' ? '<circle cx="-8" cy="-12" r="9" fill="#fff"/><circle cx="8" cy="-12" r="9" fill="#fff"/>' : '<ellipse cy="-3" rx="10" ry="8" fill="#fff" opacity=".55"/>'}
      <g class="eyes" fill="#1a1030"><circle cx="-8" cy="-12" r="3.4"/><circle cx="8" cy="-12" r="3.4"/></g><path d="M-4-7H4L0-2Z" fill="${kind === 'owl' ? '#ffb81c' : '#3a1420'}"/></g>`
  }
  const sock = (kind, color, second, pattern) => {
    const id = `sock-${++count}`, shape = 'M-23 0H23V74Q24 84 36 86H46Q66 88 66 108T46 128H6Q-23 128-23 98Z'
    const marks = {
      stripes: range(6).map(i => `<path d="M-30 ${26 + 20 * i}H70V${35 + 20 * i}H-30Z"/>`).join(''),
      dots: range(24).map(i => `<circle cx="${-18 + 15 * (i % 6) + (Math.floor(i / 6) % 2 ? 7 : 0)}" cy="${34 + 22 * Math.floor(i / 6)}" r="4.5"/>`).join(''),
      zigzag: range(4).map(i => `<path d="M-30 ${44 + 24 * i}l12-12 12 12 12-12 12 12 12-12 12 12 12-12 12 12v7l-12-12-12 12-12-12-12 12-12-12-12 12-12-12-12 12Z"/>`).join(''),
      stars: range(9).map(i => `<path transform="translate(${-10 + 26 * (i % 3) + 8 * (Math.floor(i / 3) % 2)} ${38 + 32 * Math.floor(i / 3)})" d="M0-10 3-3 10 0 3 3 0 10-3 3-10 0-3-3Z"/>`).join(''),
      checks: range(20).map(i => `<path d="M${-30 + 26 * (i % 4) + (Math.floor(i / 4) % 2 ? 13 : 0)} ${22 + 22 * Math.floor(i / 4)}h13v22h-13Z"/>`).join(''),
    }
    return `${head(kind)}<clipPath id="${id}"><path d="${shape}"/></clipPath><path d="${shape}" fill="${color}"/><g clip-path="url(#${id})" fill="${second}">${marks[pattern]}<circle cx="-12" cy="116" r="22"/><circle cx="66" cy="108" r="22"/></g>
      <rect x="-30" y="-4" width="60" height="24" rx="10" fill="#fff8ea"/>`
  }
  // Size, then the place before and after: x, y and turn
  const five = [
    [.68, 318, 128, -24, 30, 'mouse', '#ffb81c', '#d7263d', 'stripes'], [.82, 66, 116, 20, 102, 'cat', '#1f3fd1', '#8fd3ff', 'dots'], [.95, 236, 164, -40, 188, 'rabbit', '#d7263d', '#ffd9c0', 'zigzag'],
    [1.09, 134, 108, 13, 285, 'owl', '#ff8db4', '#8f1d5a', 'checks'], [1.24, 396, 100, 16, 395, 'bear', '#f4efe2', '#0f9d6e', 'stars'],
  ]
  const bricks = range(80).map(i => `<rect x="${-574 + 68 * (i % 16) + (Math.floor(i / 16) % 2 ? 34 : 0)}" y="${70 + 58 * Math.floor(i / 16)}" width="60" height="50" rx="5"/>`).join('')
  const garland = range(50).map(i => {
    const x = 20 * i - 500, y = 62 + 12 * Math.abs(Math.sin(i * Math.PI / 6))
    return `<path transform="translate(${x} ${y}) rotate(${i % 2 ? 25 : -25})" d="M0-15 15 9H-15Z" fill="${i % 2 ? '#1fae74' : '#17936a'}"/>${i % 3 ? '' : `<circle class="bulb" ${vars({ i: i % 4 })} cx="${x}" cy="${y + 8}" r="6" fill="${['#ffd23f', '#ff3d68', '#fff'][i / 3 % 3]}"/>`}`
  }).join('')
  return `<g fill="#0a4d3a">${bricks}</g><g class="fire"><path d="M120 360C100 310 150 300 146 250 190 280 176 310 200 320 214 280 236 270 232 220 290 262 266 306 290 318 312 296 316 280 312 262 360 296 372 330 356 360Z" fill="#ff7a1a"/><path d="M170 360C160 330 190 326 194 300 214 320 222 330 236 312 246 300 246 290 244 276 280 306 270 326 296 332 312 344 312 352 308 360Z" fill="#ffd23f"/></g>
    <path d="M-500 34H480V58H-500Z" fill="#fff1d6"/><path d="M-500 24H480V38H-500Z" fill="#ffd9a0"/>${garland}
    ${five.map(([size, x, y, turn, then, ...look], i) => `<g class="sock" ${vars({ x: `${x}px`, y: `${y}px`, turn: `${turn}deg`, then: `${then}px`, i })}><g class="swing" ${vars({ i })}><g transform="scale(${size})">${sock(...look)}</g></g></g>`).join('')}`
}

const scenes = { dolls, globe, birds, mirror, stockings }
export const scene = name => scenes[name]()
