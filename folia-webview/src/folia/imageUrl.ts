/**
 * 桌面端 lib/imageUrl 的浏览器等价 shim:把 http:// 升级成 https://,
 * 协议相对 '//host/x' 补成 https。WebView 无 CSP 代理,行为与桌面一致。
 */
export function httpsImageUrl(url: string): string {
  const trimmed = (url || '').trim()
  if (trimmed.startsWith('//')) return `https:${trimmed}`
  return trimmed.startsWith('http://') ? `https://${trimmed.slice('http://'.length)}` : trimmed
}
