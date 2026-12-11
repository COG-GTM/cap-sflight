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
const MBT_INSTALLERS = ['.github/workflows/deploy-btp.yml', '.devcontainer/cf-deploy/install.sh', 'README.md', '.github/deployment/kyma/scripts/prepareUiFiles.js']
const MBT_DOWNLOADERS = ['.github/workflows/deploy-btp.yml', '.devcontainer/cf-deploy/install.sh']

const root = path.join(__dirname, '..')
const pkg = JSON.parse(fs.readFileSync(path.join(root, 'package.json'), 'utf8'))
const lock = JSON.parse(fs.readFileSync(path.join(root, 'package-lock.json'), 'utf8'))
const lockEntries = Object.entries(lock.packages as Record<string, any>).filter(([key]) => key.includes('node_modules/'))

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
      const name = entry.name ?? key.slice(key.lastIndexOf('node_modules/') + 'node_modules/'.length)
      assert.ok(!COMPROMISED[name]?.includes(entry.version), `${key} resolves compromised ${name}@${entry.version}`)
      for (const [bad, versions] of Object.entries(COMPROMISED)) for (const v of versions) {
        const tarball = `/${bad}/-/${bad.split('/').pop()}-${v}.tgz`
        assert.ok(!entry.resolved?.endsWith(tarball), `${key} downloads ${tarball}`)
      }
    }
  })

  it('records a registry integrity hash for every downloaded package', () => {
    const missing = lockEntries
      .filter(([, entry]) => !entry.link && !entry.inBundle)
      .filter(([, entry]) => !/^https:\/\/registry\.npmjs\.org\//.test(entry.resolved ?? '') || !/^sha512-/.test(entry.integrity ?? ''))
      .map(([key]) => key)
    assert.deepStrictEqual(missing, [], `${missing.length} lockfile entries lack resolved/integrity`)
  })

  it('disables npm install scripts by default', () => {
    const npmrc = fs.readFileSync(path.join(root, '.npmrc'), 'utf8')
    assert.match(npmrc, /^ignore-scripts\s*=\s*true\s*$/m)
  })

  it('pins every mbt install to an exact known-good release', () => {
    for (const file of MBT_INSTALLERS) {
      const src = fs.readFileSync(path.join(root, file), 'utf8')
      assert.doesNotMatch(src, /npx\s+(?:--yes\s+|-y\s+)?mbt\b/, `${file} runs an unpinned npx mbt`)
      assert.doesNotMatch(src, /npm\s+(?:i|install)\s+(?:-g|--global)\s+mbt(?!@)/, `${file} installs an unpinned global mbt`)
      const versions = [...src.matchAll(/\bmbt@(\S+)|"mbt":\s*"([^"]+)"|MBT_VERSION[=:]\s*(\S+)/g)].map(m => m[1] ?? m[2] ?? m[3])
      for (const version of versions) {
        assert.match(version, /^\d+\.\d+\.\d+$/, `${file} uses mbt range ${version}`)
        const [major, minor, patch] = version.split('.').map(Number)
        assert.ok(major > 1 || (major === 1 && (minor > 2 || (minor === 2 && patch >= 49))), `${file} uses mbt ${version} < 1.2.49`)
      }
    }
  })

  it('verifies the checksum of every downloaded mbt binary', () => {
    for (const file of MBT_DOWNLOADERS) {
      const src = fs.readFileSync(path.join(root, file), 'utf8')
      assert.match(src, /cloud-mta-build-tool_\$\{MBT_VERSION\}/, `${file} does not download a pinned mbt release`)
      assert.match(src, /sha256sum -c/, `${file} does not verify the mbt download`)
    }
  })

})
