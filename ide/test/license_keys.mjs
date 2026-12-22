// Prints a new public key, and keys that are signed with the service's own code: good, by a stranger, for another product, ended
import { generateKeyPairSync } from 'node:crypto'
import { sign } from '../../service/worker.mjs'
const pair = () => generateKeyPairSync('ed25519')
const pkcs8 = p => p.privateKey.export({ type: 'pkcs8', format: 'der' }).toString('base64')
const ours = pair(), now = Math.floor(Date.now() / 1000)
const fields = { version: 1, product: 'ratchet-ide', subscription: 'sub_1', plan: 'monthly', expires: now + 86400 }
console.log(ours.publicKey.export({ type: 'spki', format: 'der' }).toString('base64'))
console.log(await sign(fields, pkcs8(ours)))
console.log(await sign(fields, pkcs8(pair())))
console.log(await sign({ ...fields, product: 'other' }, pkcs8(ours)))
console.log(await sign({ ...fields, expires: now - 5 }, pkcs8(ours)))
