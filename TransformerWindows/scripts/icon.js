// Draws the icon of the app for Windows: node scripts/icon.js   (needs playwright; the pictures are in packaging/, so nobody has to run this)
// The same glass and zipper as on phones. Below 64 pixels the glass fills the whole icon and the zipper has fewer, bigger teeth.
const { chromium } = require('playwright'), fs = require('fs'), path = require('path')
const out = path.join(__dirname, '..', 'packaging')

const shades = `
<linearGradient id="g" x1="0" y1="0" x2="0" y2="1"><stop offset="0" stop-color="#34363D"/><stop offset="1" stop-color="#08090B"/></linearGradient>
<radialGradient id="l" cx=".2" cy=".02" r=".85"><stop offset="0" stop-color="#fff" stop-opacity=".30"/><stop offset="1" stop-color="#fff" stop-opacity="0"/></radialGradient>
<linearGradient id="p" x1="0" y1="0" x2="1" y2="1"><stop offset="0" stop-color="#fff" stop-opacity=".28"/><stop offset=".5" stop-color="#fff" stop-opacity=".09"/><stop offset="1" stop-color="#fff" stop-opacity=".16"/></linearGradient>
<linearGradient id="e" x1="0" y1="0" x2="1" y2="1"><stop offset="0" stop-color="#fff" stop-opacity=".9"/><stop offset=".45" stop-color="#fff" stop-opacity=".16"/><stop offset="1" stop-color="#fff" stop-opacity=".5"/></linearGradient>
<linearGradient id="r" x1="0" y1="0" x2="1" y2="1"><stop offset="0" stop-color="#fff" stop-opacity=".55"/><stop offset=".5" stop-color="#fff" stop-opacity=".14"/><stop offset="1" stop-color="#fff" stop-opacity=".30"/></linearGradient>
<linearGradient id="s" x1="0" y1="0" x2="0" y2="1" gradientUnits="userSpaceOnUse" gradientTransform="translate(0 150) scale(1 720)"><stop offset="0" stop-color="#fff"/><stop offset="1" stop-color="#B4B6BE"/></linearGradient>
<filter id="b" x="-50%" y="-50%" width="200%" height="200%"><feGaussianBlur stdDeviation="30"/></filter>`

const teeth = (count, x, y, w, h, gap, r) => Array.from({ length: count }, (_, i) => `<rect x="${i % 2 ? x : x - w}" y="${y + i * (h + gap)}" width="${w}" height="${h}" rx="${r}" fill="url(#s)"/>`).join('')
const tile = stroke => `<rect x="8" y="8" width="1008" height="1008" rx="228" fill="url(#g)"/><rect x="8" y="8" width="1008" height="1008" rx="228" fill="url(#l)"/>
<rect x="${8 + stroke / 2}" y="${8 + stroke / 2}" width="${1008 - stroke}" height="${1008 - stroke}" rx="${228 - stroke / 2}" fill="none" stroke="url(#r)" stroke-width="${stroke}"/>`

const glass = `<rect x="238" y="190" width="548" height="700" rx="110" fill="#000" opacity=".55" filter="url(#b)"/>
<rect x="222" y="142" width="580" height="740" rx="118" fill="url(#p)"/><rect x="225" y="145" width="574" height="734" rx="115" fill="none" stroke="url(#e)" stroke-width="7"/>
${teeth(9, 512, 196, 64, 26, 18, 9)}<path fill-rule="evenodd" d="M470 604h84l26 158a42 42 0 0 1-42 48h-52a42 42 0 0 1-42-48zM505 706a17 17 0 0 0-17 17v24a17 17 0 0 0 17 17h14a17 17 0 0 0 17-17v-24a17 17 0 0 0-17-17z" fill="url(#s)"/>`
const big = `<svg viewBox="0 0 1024 1024"><defs>${shades}</defs>${tile(8)}<g transform="translate(512 512) scale(1.06) translate(-512 -512)">${glass}</g></svg>`
// For the installer: a dark room with light from the top, and the glass standing in it on the first and the last page.
const room = `<svg viewBox="0 0 1630 1148" preserveAspectRatio="none"><defs><linearGradient id="a" x1="0" y1="0" x2="0" y2="1"><stop offset="0" stop-color="#1B1C20"/><stop offset=".55" stop-color="#0D0E10"/><stop offset="1" stop-color="#070708"/></linearGradient>
<radialGradient id="c" cx=".16" cy="-.1" r=".8"><stop offset="0" stop-color="#fff" stop-opacity=".17"/><stop offset="1" stop-color="#fff" stop-opacity="0"/></radialGradient></defs><rect width="1630" height="1148" fill="url(#a)"/><rect width="1630" height="1148" fill="url(#c)"/></svg>`
const side = `<svg viewBox="0 0 534 1022"><defs>${shades}</defs><g transform="translate(12 175) scale(.62)translate(-112 0)">${glass}</g></svg>`
// Below that every line sits on whole pixels: teeth (how many, wide, high, space between, first one), the pull (from, to, half its width above and below), its hole.
const plans = {
  16: [3, 3, 2, 0, 3, 10, 14, 2, 2, 0, 0], 20: [4, 3, 2, 0, 3, 12, 17, 2, 3, 0, 0], 24: [4, 4, 2, 1, 3, 15, 21, 2, 3, 0, 0], 32: [4, 5, 3, 1, 4, 20, 28, 3, 5, 1, 3],
  40: [5, 6, 3, 1, 5, 26, 35, 4, 6, 2, 3], 48: [5, 7, 3, 2, 6, 32, 42, 5, 7, 2, 4],
}
const small = size => {
  const [count, w, h, gap, top, from, to, above, below, hole, tall] = plans[size], half = size / 2, round = size * 0.23, r = h / 3, corner = below * 0.45
  return `<svg viewBox="0 0 ${size} ${size}"><defs>${shades.replace('translate(0 150) scale(1 720)', `scale(1 ${size})`)}</defs>
<rect width="${size}" height="${size}" rx="${round}" fill="url(#g)"/><rect width="${size}" height="${size}" rx="${round}" fill="url(#l)"/>
<rect x=".5" y=".5" width="${size - 1}" height="${size - 1}" rx="${round - 0.5}" fill="none" stroke="url(#e)"/>
${teeth(count, half, top, w, h, gap, r)}<path fill-rule="evenodd" d="M${half - above} ${from}h${above * 2}L${half + below} ${to - corner}q0 ${corner} ${-corner} ${corner}H${half - below + corner}q${-corner} 0 ${-corner} ${-corner}z${hole ? `M${half - hole} ${to - tall - 2}h${hole * 2}v${tall}h${-hole * 2}z` : ''}" fill="url(#s)"/></svg>`
}

;(async () => {
  const browser = await chromium.launch(), entries = []
  const picture = async (width, height, svg) => {
    const page = await browser.newPage({ viewport: { width, height } })
    await page.setContent(`<style>*{margin:0}svg{display:block;width:${width}px;height:${height}px}</style>${svg}`)
    return { page, png: await page.screenshot({ omitBackground: true }) }
  }
  const draw = async (size, svg) => {
    const { page, png } = await picture(size, size, svg)
    // Dots as Windows wants them in small icons: from the bottom to the top, blue first.
    const dots = await page.evaluate(async ([data, size]) => {
      const image = new Image(); image.src = 'data:image/png;base64,' + data; await image.decode()
      const canvas = Object.assign(document.createElement('canvas'), { width: size, height: size }), context = canvas.getContext('2d')
      context.drawImage(image, 0, 0); return Array.from(context.getImageData(0, 0, size, size).data)
    }, [png.toString('base64'), size])
    await page.close()
    return { png, dots }
  }
  for (const size of [16, 20, 24, 32, 40, 48, 64, 96, 128, 256]) {
    const { png, dots } = await draw(size, size < 64 ? small(size) : big)
    if (process.argv[2]) fs.writeFileSync(path.join(process.argv[2], size + '.png'), png)
    if (size === 256) { entries.push({ size, data: png }); continue }
    const mask = Math.ceil(size / 32) * 4 * size, data = Buffer.alloc(40 + size * size * 4 + mask)
    data.writeUInt32LE(40, 0); data.writeInt32LE(size, 4); data.writeInt32LE(size * 2, 8); data.writeUInt16LE(1, 12); data.writeUInt16LE(32, 14); data.writeUInt32LE(size * size * 4 + mask, 20)
    for (let y = 0; y < size; y++) for (let x = 0; x < size; x++) {
      const from = (y * size + x) * 4, to = 40 + ((size - 1 - y) * size + x) * 4
      data[to] = dots[from + 2]; data[to + 1] = dots[from + 1]; data[to + 2] = dots[from]; data[to + 3] = dots[from + 3]
      if (!dots[from + 3]) data[40 + size * size * 4 + (size - 1 - y) * Math.ceil(size / 32) * 4 + (x >> 3)] |= 128 >> (x & 7)
    }
    entries.push({ size, data })
  }
  const head = Buffer.alloc(6 + 16 * entries.length); head.writeUInt16LE(1, 2); head.writeUInt16LE(entries.length, 4)
  let at = head.length
  entries.forEach(({ size, data }, i) => {
    const o = 6 + 16 * i
    head[o] = head[o + 1] = size & 255; head.writeUInt16LE(1, o + 4); head.writeUInt16LE(32, o + 6); head.writeUInt32LE(data.length, o + 8); head.writeUInt32LE(at, o + 12); at += data.length
  })
  fs.writeFileSync(path.join(out, 'icon.ico'), Buffer.concat([head, ...entries.map(e => e.data)]))
  fs.writeFileSync(path.join(out, 'icon.png'), (await draw(512, big)).png)
  for (const [name, width, height, svg] of [['back', 1630, 1148, room], ['side', 534, 1022, side]])
    fs.writeFileSync(path.join(out, `setup-${name}.png`), (await picture(width, height, svg)).png)
  await browser.close()
})()
