// Draws the icon of the app for Windows: node scripts/icon.js   (needs playwright; the pictures are in packaging/, so nobody has to run this)
// The icons of both phones come from here too, so that it's the same mark everywhere.
const { chromium } = require('playwright'), fs = require('fs'), path = require('path')
const out = path.join(__dirname, '..', 'packaging')

// Two streams become one T. All of it is made of straight lines and quarter circles, so every platform can draw the very same shape.
const T = 146, TOP = 292, R = 190, LEFT = 269, LOW = 739, H = T / 2, MIRROR = 'matrix(-1 0 0 1 1024 0)'
const line = `M${LEFT} ${TOP}H${512 - R}A${R} ${R} 0 0 1 512 ${TOP + R}V${LOW}`
/** The edge of one stream, [by] wider on every side. */
const edge = (by = 0) => { const h = H + by; return `M${LEFT} ${TOP - h}H${512 - R}A${R + h} ${R + h} 0 0 1 ${512 + h} ${TOP + R}V${LOW}A${h} ${h} 0 0 1 ${512 - h} ${LOW}V${TOP + R}A${R - h} ${R - h} 0 0 0 ${512 - R} ${TOP + h}H${LEFT}A${h} ${h} 0 0 1 ${LEFT} ${TOP - h}Z` }
/** The same mark in one colour: the left stream ends [gap] before the right one. */
const plain = (gap = 24) => {
  const far = R + H + gap, d = 2 * R, y = TOP + R, meet = r => { const a = (r * r - far * far + d * d) / (2 * d); return [512 - R + a, y - Math.sqrt(r * r - a * a)].map(v => v.toFixed(1)) }
  const [ax, ay] = meet(R + H), [bx, by] = meet(R - H), flip = v => 1024 - v
  return `M${LEFT},${TOP - H}H${512 - R}A${R + H},${R + H} 0 0 1 ${ax},${ay}A${far},${far} 0 0 0 ${bx},${by}A${R - H},${R - H} 0 0 0 ${512 - R},${TOP + H}H${LEFT}A${H},${H} 0 0 1 ${LEFT},${TOP - H}Z` +
    `M${flip(LEFT)},${TOP - H}H${512 + R}A${R + H},${R + H} 0 0 0 ${512 - H},${y}V${LOW}A${H},${H} 0 0 0 ${512 + H},${LOW}V${y}A${R - H},${R - H} 0 0 1 ${512 + R},${TOP + H}H${flip(LEFT)}A${H},${H} 0 0 0 ${flip(LEFT)},${TOP - H}Z`
}
const cool = [[0, '35DBFF'], [.42, '4F7BFF'], [.8, '8B4DFF'], [1, 'A24BFF']], warm = [[0, 'FFA257'], [.4, 'FF4F8B'], [.8, 'C445DE'], [1, '8B4DFF']]
const stops = list => list.map(([at, color, alpha = 1]) => `<stop offset="${at}" stop-color="#${color}" stop-opacity="${alpha}"/>`).join('')
const shades = `
<linearGradient id="g" x1="0" y1="0" x2="0" y2="1">${stops([[0, '26272E'], [.5, '0E0F13'], [1, '040405']])}</linearGradient>
<radialGradient id="l" cx=".28" cy="-.08" r=".95">${stops([[0, 'fff', .22], [1, 'fff', 0]])}</radialGradient>
<linearGradient id="r" x1="0" y1="0" x2="1" y2="1">${stops([[0, 'fff', .5], [.5, 'fff', .12], [1, 'fff', .26]])}</linearGradient>
<linearGradient id="c" x1="196" y1="260" x2="512" y2="812" gradientUnits="userSpaceOnUse">${stops(cool)}</linearGradient>
<linearGradient id="w" x1="196" y1="260" x2="512" y2="812" gradientUnits="userSpaceOnUse">${stops(warm)}</linearGradient>
<linearGradient id="h" x1="0" y1="${TOP - H}" x2="0" y2="${LOW + H}" gradientUnits="userSpaceOnUse">${stops([[0, 'fff', .9], [.2, 'fff', .14], [.7, 'fff', .1], [1, 'fff', .55]])}</linearGradient>
<linearGradient id="m" x1="0" y1="${TOP - H}" x2="0" y2="${LOW + H}" gradientUnits="userSpaceOnUse">${stops([[0, 'fff'], [1, 'A9ABB3']])}</linearGradient>
<filter id="b" x="-80%" y="-80%" width="260%" height="260%"><feGaussianBlur stdDeviation="58"/></filter><filter id="s" x="-50%" y="-50%" width="200%" height="200%"><feGaussianBlur stdDeviation="17"/></filter><filter id="i" x="-20%" y="-60%" width="140%" height="220%"><feGaussianBlur stdDeviation="8"/></filter>
<clipPath id="k"><path d="${edge()}"/></clipPath>`

const tile = stroke => `<rect x="8" y="8" width="1008" height="1008" rx="228" fill="url(#g)"/><rect x="8" y="8" width="1008" height="1008" rx="228" fill="url(#l)"/>
<rect x="${8 + stroke / 2}" y="${8 + stroke / 2}" width="${1008 - stroke}" height="${1008 - stroke}" rx="${228 - stroke / 2}" fill="none" stroke="url(#r)" stroke-width="${stroke}"/>`
const shine = `<g clip-path="url(#k)"><path d="M0 ${TOP - H + 7}H1024" stroke="#fff" stroke-width="36" opacity=".5" filter="url(#i)"/></g><path d="${edge(-2.75)}" fill="none" stroke="url(#h)" stroke-width="5.5"/>`
/** The mark in colour. [glow] is how much it shines, [fine] whether its edges catch the light. */
const mark = (glow = .75, fine = true) => `${glow ? `<g filter="url(#b)" opacity="${glow}"><path d="${edge()}" fill="url(#c)"/><path d="${edge()}" fill="url(#w)" transform="${MIRROR}"/></g>` : ''}
<path d="${edge()}" fill="url(#c)"/>${fine ? shine : ''}<g clip-path="url(#k)"><path d="${edge(6)}" transform="${MIRROR}" opacity=".5" filter="url(#s)"/></g><path d="${edge()}" fill="url(#w)" transform="${MIRROR}"/>${fine ? `<g transform="${MIRROR}">${shine}</g>` : ''}`
const sheet = (body, box = '0 0 1024 1024') => `<svg viewBox="${box}"><defs>${shades}</defs>${body}</svg>`
const big = sheet(`${tile(8)}<g transform="translate(512 512) scale(1.02) translate(-512 -516)">${mark()}</g>`)
// Phones cut the corners themselves. The second one is for dark screens, the third is coloured by the phone.
const phone = sheet(`<rect width="1024" height="1024" fill="url(#g)"/><rect width="1024" height="1024" fill="url(#l)"/><g transform="translate(512 512) scale(1.04) translate(-512 -516)">${mark()}</g>`)
const dark = sheet(`<g transform="translate(512 512) scale(1.04) translate(-512 -516)">${mark(.5)}</g>`)
const grey = sheet(`<rect width="1024" height="1024" fill="#000"/><g transform="translate(512 512) scale(1.04) translate(-512 -516)"><path d="${plain()}" fill="url(#m)"/></g>`)
// For the installer: a dark room with light from the top, and the mark hanging in it on the first and the last page.
const room = `<svg viewBox="0 0 1630 1148" preserveAspectRatio="none"><defs><linearGradient id="a" x1="0" y1="0" x2="0" y2="1">${stops([[0, '1B1C20'], [.55, '0D0E10'], [1, '070708']])}</linearGradient>
<radialGradient id="c" cx=".16" cy="-.1" r=".8">${stops([[0, 'fff', .17], [1, 'fff', 0]])}</radialGradient></defs><rect width="1630" height="1148" fill="url(#a)"/><rect width="1630" height="1148" fill="url(#c)"/></svg>`
const side = sheet('<g transform="translate(-42 190) scale(.6)">' + mark() + '</g>', '0 0 534 1022')
// Small ones are all mark: bigger, without light around it. The two streams get a dark line between them, so that one sees them.
const small = size => {
  const grow = size <= 20 ? 1.36 : size <= 32 ? 1.30 : 1.22
  return sheet(`<rect width="1024" height="1024" rx="236" fill="url(#g)"/><rect width="1024" height="1024" rx="236" fill="url(#l)"/><rect x="${512 / size}" y="${512 / size}" width="${1024 - 1024 / size}" height="${1024 - 1024 / size}" rx="${236 - 512 / size}" fill="none" stroke="url(#r)" stroke-width="${1024 / size}"/>
<g transform="translate(512 512) scale(${grow}) translate(-512 -516)">${mark(0, false)}</g>`)
}

// What Android draws by itself.
const android = path.join(out, '..', '..', 'TransformerAndroid', 'app', 'src', 'main', 'res', 'drawable'), apple = path.join(out, '..', '..', 'Transformer', 'App', 'Assets.xcassets', 'AppIcon.appiconset')
const ramp = (attribute, list, flipped) => { const x = v => flipped ? 1024 - v : v; return `<aapt:attr name="android:${attribute}"><gradient android:type="linear" android:startX="${x(196)}" android:startY="260" android:endX="${x(512)}" android:endY="812">${list.map(([at, color]) => `<item android:offset="${at}" android:color="#FF${color}"/>`).join('')}</gradient></aapt:attr>` }
const light = `<aapt:attr name="android:strokeColor"><gradient android:type="linear" android:startX="0" android:startY="${TOP - H}" android:endX="0" android:endY="${LOW + H}"><item android:offset="0" android:color="#E6FFFFFF"/><item android:offset="0.2" android:color="#24FFFFFF"/><item android:offset="0.7" android:color="#1AFFFFFF"/><item android:offset="1" android:color="#8CFFFFFF"/></gradient></aapt:attr>`
const flip = d => d.replace(/([MHVA])([^MHVAZ]*)/g, (_, c, rest) => { const n = rest.trim().split(/[ ,]+/).map(Number); return c === 'V' ? `V${n}` : c === 'H' ? `H${1024 - n[0]}` : c === 'M' ? `M${1024 - n[0]},${n[1]}` : `A${n[0]},${n[1]} 0 0 ${1 - n[4]} ${1024 - n[5]},${n[6]}` })
const note = '<!-- Drawn by TransformerWindows/scripts/icon.js -->\n'
const vector = (size, box, body) => `${note}<vector xmlns:android="http://schemas.android.com/apk/res/android" xmlns:aapt="http://schemas.android.com/aapt" android:width="${size}dp" android:height="${size}dp" android:viewportWidth="${box}" android:viewportHeight="${box}">\n${body}\n</vector>\n`
const SCALE = 0.0765, shift = (54 - 512 * SCALE).toFixed(3), rise = (54 - 512 * SCALE).toFixed(3)
const placed = body => `<group android:scaleX="${SCALE}" android:scaleY="${SCALE}" android:translateX="${shift}" android:translateY="${rise}">\n${body}\n</group>`
const front = placed(`<path android:pathData="${edge()}">${ramp('fillColor', cool)}</path>
<path android:pathData="${edge(-3)}" android:strokeWidth="6">${light}</path>
<group><clip-path android:pathData="${edge()}"/>
${[54, 40, 27, 15].map(by => `<path android:pathData="${flip(edge(by > R - H ? R - H - 1 : by))}" android:fillColor="#1F000000"/>`).join('\n')}</group>
<path android:pathData="${flip(edge())}">${ramp('fillColor', warm, true)}</path>
<path android:pathData="${flip(edge(-3))}" android:strokeWidth="6">${light}</path>`)
const glow = (x, y, reach, color) => `<path android:pathData="M0,0h108v108h-108z"><aapt:attr name="android:fillColor"><gradient android:type="radial" android:centerX="${x}" android:centerY="${y}" android:gradientRadius="${reach}"><item android:offset="0" android:color="#${color[0]}${color[1]}"/><item android:offset="0.5" android:color="#${(parseInt(color[0], 16) * .36 | 0).toString(16).padStart(2, '0')}${color[1]}"/><item android:offset="1" android:color="#00${color[1]}"/></gradient></aapt:attr></path>`
const back = `<path android:pathData="M0,0h108v108h-108z"><aapt:attr name="android:fillColor"><gradient android:type="linear" android:startX="54" android:startY="14" android:endX="54" android:endY="94"><item android:offset="0" android:color="#FF26272E"/><item android:offset="0.5" android:color="#FF0E0F13"/><item android:offset="1" android:color="#FF040405"/></gradient></aapt:attr></path>
${glow(38, 14, 62, ['38', 'FFFFFF'])}\n${glow(38, 39, 25, ['80', '35B4FF'])}\n${glow(70, 39, 25, ['80', 'FF7A5B'])}\n${glow(54, 62, 24, ['78', 'A24BFF'])}`
const files = {
  'icon_front.xml': vector(108, 108, front), 'icon_back.xml': vector(108, 108, back),
  'icon_plain.xml': vector(108, 108, placed(`<path android:fillColor="#FFFFFFFF" android:pathData="${plain(30)}"/>`)),
  'mark.xml': vector(24, 24, `<group android:scaleX="0.0332" android:scaleY="0.0332" android:translateX="-5" android:translateY="-5.13">\n<path android:fillColor="#FFFFFFFF" android:pathData="${plain(36)}"/>\n</group>`),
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
  for (const [name, text] of Object.entries(files)) fs.writeFileSync(path.join(android, name), text)
  for (const [name, svg] of Object.entries({ icon: phone, dark, tinted: grey })) fs.writeFileSync(path.join(apple, name + '.png'), (await picture(1024, 1024, svg)).png)
  await browser.close()
})()
