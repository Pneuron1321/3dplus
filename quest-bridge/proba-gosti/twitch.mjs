// 2.8.45: картинка гостя плеером Twitch. Плеер подставной (их сеть со стола закрыта): шлёт те же сообщения, что настоящий (сняты 27.12).
//   node twitch.mjs ПОРТ ПАПКА PLAYWRIGHT CHROMIUM ТОН.wav
import fs from 'node:fs';
const [port, out, pw, chrome, ton] = process.argv.slice(2);
const { chromium, devices } = await import(pw);
const sleep = (ms) => new Promise((r) => setTimeout(r, ms));
for (let i = 0; !fs.existsSync(out + '/klyuchi.json'); i++) { if (i > 300) throw new Error('нет стенда'); await sleep(200); }
const kl = JSON.parse(fs.readFileSync(out + '/klyuchi.json', 'utf8'));
const b = await chromium.launch({ executablePath: chrome || undefined, args: ['--use-fake-ui-for-media-stream', '--use-fake-device-for-media-stream', '--use-file-for-fake-audio-capture=' + ton, '--autoplay-policy=no-user-gesture-required'] });
const osh = []; const da = (x, t) => { console.log(x ? '✓' : '✗', t); if (!x) osh.push(t); };
const PLEER = `<body style="margin:0;background:linear-gradient(120deg,#3a1c71,#d76d77,#ffaf7b);height:100vh"><script>
const P=(e,params,ns)=>parent.postMessage({eventName:e,params,namespace:ns},'*');
const st=(lat,muted)=>P('UPDATE_STATE',{channelName:'proba_kanal',muted,volume:.5,playback:'Playing',stats:{videoStats:{hlsLatencyBroadcaster:lat,videoResolution:'1920x1080'}}},'twitch-embed-player-proxy');
let lat=0,muted=true;addEventListener('message',e=>{if(e.data.proba){({lat,muted}=e.data);if(e.data.sob)P(e.data.sob,{},'twitch-embed');else st(lat,muted)}});
setTimeout(()=>P('playing',{},'twitch-embed'),300);setInterval(()=>lat&&st(lat,muted),300)</script>`;
async function voyti(opts, klyuch, imya) {
  const c = await b.newContext(Object.assign({ permissions: ['camera', 'microphone'], locale: 'ru-RU' }, opts));
  await c.route('https://player.twitch.tv/**', (r) => { voyti.adres = r.request().url(); voyti.referer = r.request().headers().referer; return r.fulfill({ contentType: 'text/html', body: PLEER }); });
  const p = await c.newPage(); p.on('pageerror', (e) => osh.push('pageerror ' + e.message)); p.on('console', (m) => { if (m.type() === 'error') osh.push('console ' + m.text()); });
  await p.addInitScript(() => { const o = WebSocket.prototype.send; window.POSL = []; WebSocket.prototype.send = function (d) { if (typeof d === 'string' && d.includes('"sam"')) window.POSL.push(JSON.parse(d)); return o.call(this, d); }; });
  await p.goto(`http://127.0.0.1:${port}/?proba#k=` + klyuch); await p.fill('#imya', imya); await p.click('#knRazreshit'); await p.waitForSelector('#knVoyti:not([hidden])'); await p.click('#knVoyti');
  await p.waitForSelector('#ekranEfir:not([hidden])'); return p;
}
const posl = (p) => p.evaluate(() => window.POSL[window.POSL.length - 1]);
const pleer = async (p, d) => { await (await (await p.waitForSelector('#tv iframe')).contentFrame()).evaluate((d) => postMessage(Object.assign({ proba: 1 }, d), '*'), d); };
try {
  const m = await voyti({ viewport: { width: 1360, height: 950 } }, kl.moder + '&r=m', 'Мод');
  da(await m.isHidden('#tvPod') && (await posl(m)).prevyu === true, 'канала нет (старый скрипт) — картинка из шлема, как раньше');
  fs.writeFileSync(out + '/twitch', 'proba_kanal');
  await m.waitForSelector('#tv iframe', { timeout: 8000 });
  const u = new URL(voyti.adres);
  da(u.searchParams.get('channel') === 'proba_kanal' && u.searchParams.get('parent') === '127.0.0.1' && u.searchParams.get('muted') === 'true', 'плеер: канал, наш адрес, без звука');
  da(!voyti.adres.includes(kl.moder) && !voyti.referer, 'ключ гостя в Twitch не уходит');
  await sleep(700); await pleer(m, { lat: 4.2, muted: true }); await sleep(1500);
  let x = await posl(m); da(x.prevyu === false && x.zad > 3300 && x.zad <= 4200, `маленькая картинка шлему не нужна, звук игры придержан: ${x.zad} мс из 4200`);
  da((await m.textContent('#tvPod')).includes('отстаёт на 4 с'), 'подпись говорит, на сколько отстаёт');
  const n0 = await m.evaluate(() => window.POSL.length); for (const l of [4.3, 4.1, 4.25, 4.15]) { await pleer(m, { lat: l, muted: true }); await sleep(200); }
  da(await m.evaluate(() => window.POSL.length) === n0, 'мелкая дрожь отставания звук не дёргает');
  const w = await m.evaluate(() => document.querySelector('#prevyuBlok').getBoundingClientRect().width); da(w > 1100, 'на компьютере картинка крупная: ' + Math.round(w));
  await m.screenshot({ path: out + '/tw-komp.png' });
  await pleer(m, { lat: 4.2, muted: false }); await sleep(400); da((await m.textContent('#tvPod')).includes('Выключи звук'), 'включил звук в плеере — предупреждение про эхо');
  da(await m.locator('button', { hasText: /Без задержки|Качество Twitch/ }).count() === 0, 'кнопок выбора нет: картинка только с Twitch');
  await m.reload(); await m.click('#knRazreshit'); await m.waitForSelector('#knVoyti:not([hidden])'); await m.click('#knVoyti'); await m.waitForSelector('#tv iframe'); await sleep(600); da((await posl(m)).prevyu === false, 'вернулся на страницу — снова Twitch, шлем маленькую картинку не кодирует');
  await pleer(m, { lat: 3, muted: true }); await sleep(300); await pleer(m, { sob: 'offline', lat: 0 }); await sleep(400);
  x = await posl(m); da(x.prevyu === false && x.zad === 0 && (await m.textContent('#tvPod')).includes('эфира сейчас нет'), 'на Twitch эфира нет — так и сказано, звук игры сразу');
  await pleer(m, { sob: 'online', lat: 0 }); await sleep(100); await pleer(m, { lat: 5, muted: true }); await sleep(500); x = await posl(m); da(x.zad > 4000, 'эфир появился — картинка и звук снова вместе');
  const g = await voyti(devices['iPhone 13'], kl.moder + '&r=m', 'Айфон'); await g.waitForSelector('#tv iframe'); await sleep(600); await pleer(g, { lat: 6, muted: true }); await sleep(700);
  const r = await g.evaluate(() => { const f = document.querySelector('#tv iframe').getBoundingClientRect(); return [f.width, f.height, document.documentElement.scrollWidth, innerWidth]; });
  da(r[0] >= 400 && r[1] >= 300, 'айфон: плеер не меньше 400×300 — ' + r.slice(0, 2).join('×')); da(r[2] <= r[3], 'айфон: страница вбок не едет');
  await g.screenshot({ path: out + '/tw-ayfon.png' });
  await g.click('#knVLait'); await sleep(400); x = await posl(g); da(!(await g.$('#tv iframe')) && x.zad === 0, '⚡ Лайт — плеер убран');
} catch (e) { osh.push(e.stack); }
console.log(osh.length ? 'ОШИБКИ:\n' + osh.join('\n') : 'ВСЁ ✓'); await b.close(); process.exit(osh.length ? 1 : 0);
