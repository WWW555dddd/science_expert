const base = import.meta.env.BASE_URL + 'service-regions/'
let manifest
const recentlyUsed = new Map()

async function localFile(name) {
  const response = await fetch(base + name, { credentials: 'same-origin' })
  if (!response.ok) throw new Error('未能读取离线区划索引')
  return response
}

export function loadRegionCatalog() {
  if (!manifest) {
    manifest = localFile('catalog.json').then(response => response.json()).catch(error => {
      manifest = undefined
      throw error
    })
  }
  return manifest
}

export function loadProvince(snapshot, code) {
  if (!/^\d{4}-\d{2}-\d{2}$/.test(snapshot) || !/^\d{2}$/.test(code)) {
    return Promise.reject(new Error('区划索引版本无效'))
  }
  const key = snapshot + '/' + code + '.gz'
  if (recentlyUsed.has(key)) return recentlyUsed.get(key)
  const loading = localFile(key).then(async response => {
    const bytes = new Uint8Array(await response.arrayBuffer())
    // Some web servers transparently decode .gz resources.
    if (bytes[0] === 31 && bytes[1] === 139) {
      const text = new Response(new Blob([bytes]).stream().pipeThrough(new DecompressionStream('gzip')))
      return text.json()
    }
    return JSON.parse(new TextDecoder().decode(bytes))
  }).catch(error => {
    recentlyUsed.delete(key)
    throw error
  })
  if (recentlyUsed.size >= 4) recentlyUsed.delete(recentlyUsed.keys().next().value)
  recentlyUsed.set(key, loading)
  return loading
}

export function regionOptions(provinces, tree, path, level) {
  if (!level) return Object.keys(provinces)
  let children = tree
  for (let i = 1; i < level; i++) {
    if (!children || !Object.hasOwn(children, path[i])) return []
    children = children[path[i]]
  }
  return Array.isArray(children) ? children : Object.keys(children || {})
}
