// Makes the pair of keys for licenses. node service/new-key.mjs <file for the private key>
// The private key goes into the Worker's secret LICENSE_PRIVATE_KEY and nowhere else. The public one is for the IDE and the Worker.
import { generateKeyPairSync } from 'node:crypto'
import { writeFileSync } from 'node:fs'
if (!process.argv[2]) throw new Error('Name a file for the private key, outside of the repository')
const { publicKey, privateKey } = generateKeyPairSync('ed25519')
writeFileSync(process.argv[2], privateKey.export({ type: 'pkcs8', format: 'der' }).toString('base64'), { mode: 0o600, flag: 'wx' })
console.log(publicKey.export({ type: 'spki', format: 'der' }).toString('base64'))
