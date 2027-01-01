import DOMPurify from 'dompurify'
import { safeLink, type Homepage } from '@/types/homepage'

export function htmlDocument(page: Homepage, version: number, preview: boolean) {
  const values: Record<string, string> = {
    siteName: page.site.name, siteLogo: page.site.logo, copyright: page.site.copyright,
    loginUrl: '/login', version: 'V' + version,
  }
  const escape = (value: string) => value.replaceAll('&', '&amp;').replaceAll('<', '&lt;')
    .replaceAll('>', '&gt;').replaceAll('"', '&quot;').replaceAll("'", '&#39;')
  const source = page.html.replace(/\{\{(\w+)\}\}/g, (token, name: string) =>
    Object.hasOwn(values, name) ? escape(values[name]!) : token)
  const root = DOMPurify.sanitize(source, {
    WHOLE_DOCUMENT: true, RETURN_DOM: true,
    ADD_ATTR: ['target'],
    FORBID_TAGS: ['base', 'meta', 'link', 'form', 'input', 'textarea', 'button', 'select', 'iframe', 'object', 'embed'],
    FORBID_ATTR: ['srcset', 'ping', 'download'],
  })
  if (!root) return ''
  for (const link of root.querySelectorAll('a')) {
    const href = safeLink(link.getAttribute('href') || '')
    link.removeAttribute('xlink:href')
    if (preview) link.removeAttribute('href')
    else {
      link.setAttribute('href', href)
      if (link.getAttribute('target') === '_blank') link.setAttribute('rel', 'noopener noreferrer')
      else if (!href.startsWith('#')) link.setAttribute('target', '_top')
      else link.removeAttribute('target')
    }
  }
  const policy = "default-src 'none'; style-src 'unsafe-inline'; img-src https: data:; font-src https: data:; base-uri 'none'; form-action 'none'"
  const css = page.css.replace(/<\/style/gi, '<\\/style')
  return '<!doctype html><html><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">' +
    '<meta http-equiv="Content-Security-Policy" content="' + policy + '">' +
    (root.querySelector('head')?.innerHTML ?? '') + '<style>' + css + '</style></head>' +
    (root.querySelector('body')?.outerHTML ?? '<body></body>') + '</html>'
}
