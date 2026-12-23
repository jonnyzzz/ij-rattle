// Packs the names of a gift into the part of its link behind the #, as base64url, and reads them again.
//
// The code is symmetric, and its key is here for everybody to read. So it keeps nothing secret, and proves nothing about who made a link: it only keeps names from being
// read or changed in passing. A link that was cut off or changed, or that is of another theorem, has no names.

const KEY = 'ratchet-ide.dev gift 1'
const bytes = text => new TextEncoder().encode(text)

// FNV-1a, 32 bits
function sum(...parts) {
  let hash = 0x811c9dc5
  for (const part of parts) for (const byte of [...part, 0xff]) hash = Math.imul(hash ^ byte, 0x01000193) >>> 0
  return hash
}

// The same again undoes it. The numbers are those of mulberry32, from the checksum on
function mix(data, seed) {
  let state = seed
  return data.map(byte => {
    state = (state + 0x6d2b79f5) >>> 0
    let next = Math.imul(state ^ (state >>> 15), state | 1)
    next ^= next + Math.imul(next ^ (next >>> 7), next | 61)
    return byte ^ ((next ^ (next >>> 14)) & 0xff)
  })
}

export function pack(slug, to, from) {
  const data = bytes(JSON.stringify([to, from])), check = sum(bytes(KEY), bytes(slug), data)
  const all = [check >>> 24, check >>> 16 & 0xff, check >>> 8 & 0xff, check & 0xff, ...mix(data, check)]
  return btoa(String.fromCharCode(...all)).replaceAll('+', '-').replaceAll('/', '_').replaceAll('=', '')
}

/** The names as [to, from], or null if they aren't as [pack] has made them for this theorem. */
export function unpack(slug, code) {
  try {
    const all = Uint8Array.from(atob(code.replaceAll('-', '+').replaceAll('_', '/')), letter => letter.charCodeAt(0))
    if (all.length < 5) return null
    const check = (all[0] << 24 | all[1] << 16 | all[2] << 8 | all[3]) >>> 0, data = mix(all.slice(4), check)
    if (sum(bytes(KEY), bytes(slug), data) !== check) return null
    const names = JSON.parse(new TextDecoder().decode(data))
    return Array.isArray(names) && names.length === 2 && names.every(name => typeof name === 'string') ? names : null
  } catch {
    return null
  }
}
