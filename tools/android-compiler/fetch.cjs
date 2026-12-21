// Download only the locked Termux inputs. Do not execute package install scripts.
const fs = require('node:fs'), cp = require('node:child_process'), crypto = require('node:crypto')
const lock = require('./packages.json')
for (const arch of Object.keys(lock)) {
  const dir = '.local-android/compiler/' + arch
  fs.mkdirSync(dir, {recursive:true})
  for (const [name, [path, hash]] of Object.entries(lock[arch])) {
    const file = dir + '/' + name + '.deb'
    const valid = () => fs.existsSync(file) && crypto.createHash('sha256').update(fs.readFileSync(file)).digest('hex') === hash
    if (!valid()) cp.execFileSync('curl.exe',['-fsSL','--retry','3','--max-time','360','https://packages.termux.dev/apt/termux-main/'+path,'-o',file])
    if (!valid()) throw Error('Package digest mismatch: '+name)
    console.log(arch, name)
  }
}
