import assert from 'node:assert'
import fs from 'node:fs'
import path from 'node:path'

// Releases published with a credential-stealing preinstall script on 2026-04-29
// (GHSA-pvw4-cvr4-97p8 / CVE-2026-46421 and the matching mbt compromise).
const COMPROMISED: Record<string, string[]> = {
  '@cap-js/db-service': ['2.10.1'],
  '@cap-js/postgres': ['2.2.2'],
  '@cap-js/sqlite': ['2.2.2'],
  'mbt': ['1.2.48'],
}

const root = path.join(__dirname, '..')
const read = (file: string) => fs.readFileSync(path.join(root, file), 'utf8')
const pkg = JSON.parse(read('package.json'))
const lock = JSON.parse(read('package-lock.json'))
const lockEntries = Object.entries(lock.packages as Record<string, any>)
const nameOf = (key: string, entry: any) => entry.name ?? key.slice(key.lastIndexOf('node_modules/') + 'node_modules/'.length)

describe('npm supply chain', () => {

  it('does not declare a compromised release in package.json', () => {
    for (const field of ['dependencies', 'devDependencies', 'optionalDependencies', 'overrides']) {
      for (const [name, range] of Object.entries(pkg[field] ?? {})) {
        assert.ok(!COMPROMISED[name]?.includes(String(range)), `${field}.${name} pins compromised ${range}`)
      }
    }
  })

  it('does not resolve a compromised release in package-lock.json', () => {
    for (const [key, entry] of lockEntries) {
      if (!key.includes('node_modules/')) continue
      const name = nameOf(key, entry)
      assert.ok(!COMPROMISED[name]?.includes(entry.version), `${key} resolves compromised ${name}@${entry.version}`)
      for (const [bad, versions] of Object.entries(COMPROMISED)) for (const v of versions) {
        const tarball = `/${bad}/-/${bad.split('/').pop()}-${v}.tgz`
        assert.ok(!entry.resolved?.endsWith(tarball), `${key} downloads ${tarball}`)
      }
    }
  })

  it('pins mbt to a known-good release in the lockfile', () => {
    const mbt = lock.packages['node_modules/mbt']
    assert.ok(pkg.devDependencies?.mbt, 'mbt must be a devDependency so the MTA build uses the lockfile copy')
    assert.ok(mbt, 'mbt missing from package-lock.json')
    const [major, minor, patch] = mbt.version.split('.').map(Number)
    assert.ok(major > 1 || (major === 1 && (minor > 2 || (minor === 2 && patch >= 49))), `mbt ${mbt.version} < 1.2.49`)
  })

  it('records a registry integrity hash for every downloaded package', () => {
    const missing = lockEntries
      .filter(([key, entry]) => key.includes('node_modules/') && !entry.link && !entry.inBundle)
      .filter(([, entry]) => !/^https:\/\/registry\.npmjs\.org\//.test(entry.resolved ?? '') || !/^sha512-/.test(entry.integrity ?? ''))
      .map(([key]) => key)
    assert.deepStrictEqual(missing, [], `${missing.length} lockfile entries lack resolved/integrity`)
  })

  it('disables npm install scripts by default', () => {
    const npmrc = read('.npmrc')
    assert.match(npmrc, /^ignore-scripts\s*=\s*true\s*$/m)
  })

  it('does not fetch mbt from the registry at build time', () => {
    for (const file of ['.github/workflows/deploy-btp.yml', '.devcontainer/cf-deploy/install.sh']) {
      const src = read(file)
      assert.doesNotMatch(src, /npx\s+(?:--yes\s+|-y\s+)?mbt\b/, `${file} runs an unpinned npx mbt`)
      assert.doesNotMatch(src, /npm\s+(?:i|install)\s+(?:-g|--global)\s+mbt(?!@\d)/, `${file} installs an unpinned global mbt`)
    }
  })

})
