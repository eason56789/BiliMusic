#!/usr/bin/env node
/**
 * BiliMusic 手机端「多音源搜索」协议 / 解析验证脚本（不参与打包，可随时用 node 复跑）
 *
 * 用法：
 *   node scripts/verify-search-parsers.mjs            # 跑全部音源
 *   node scripts/verify-search-parsers.mjs netease    # 只跑某个音源：netease / qq / kugou / qishui
 *
 * 说明：
 * - 本脚本镜像 app 端 Kotlin 解析逻辑（NeteaseApiClient.backfillSearchCovers /
 *   NeteaseSongParser、QqApi.search、KugouApi.search / getArtistSongs、QishuiApi 等）
 *   去请求真实接口，用于确认「线上返回结构」与手机端假设一致。
 * - 依赖 Node 18+ 内置 fetch / crypto（无需 npm install）。
 * - QQ 在部分出口 IP 会返回 req.code=2001（要求登录），属已知风控，脚本只报告不算失败。
 */

import { createCipheriv, createHash, publicEncrypt, constants, randomInt, randomBytes } from 'node:crypto';
import { readFileSync } from 'node:fs';

const UA_MOBILE =
  'Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36';
const UA_DESKTOP =
  'Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Safari/537.36';

const KEYWORD = process.env.BM_KEYWORD || '周杰伦 晴天';
const only = process.argv[2] || 'all';

let failed = 0;
function check(name, cond, extra = '') {
  if (cond) console.log(`  PASS  ${name}${extra ? ' — ' + extra : ''}`);
  else {
    failed++;
    console.log(`  FAIL  ${name}${extra ? ' — ' + extra : ''}`);
  }
}

async function fetchJson(url, init = {}, retries = 3) {
  let lastErr;
  for (let i = 0; i < retries; i++) {
    try {
      const r = await fetch(url, init);
      const text = await r.text();
      return { status: r.status, json: JSON.parse(text), text };
    } catch (e) {
      lastErr = e;
    }
  }
  throw lastErr;
}

// ============================== 网易云（WEAPI 经典 /search/get） ==============================
const NE_BASE62 = 'abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789';
const NE_PRESET_KEY = '0CoJUm6Qyw8W8jud';
const NE_IV = '0102030405060708';
const NE_PUBLIC_KEY = `-----BEGIN PUBLIC KEY-----
MIGfMA0GCSqGSIb3DQEBAQUAA4GNADCBiQKBgQDgtQn2JZ34ZC28NWYpAUd98iZ37BUrX/aKzmFb
t7clFSs6sXqHauqKWqdtLkF2KexO40H1YTX8z2lSgBBOAxLsvaklV8k4cBFK9snQXE9/DDaFt6Rr7iVZ
MldczhC0JNgTz+SHXT6CBHuX3e9SdB1Ua44oncaTWz7OBGLbCiK45wIDAQAB
-----END PUBLIC KEY-----`;

function neAes(text, key) {
  const c = createCipheriv('aes-128-cbc', Buffer.from(key, 'utf8'), Buffer.from(NE_IV, 'utf8'));
  return Buffer.concat([c.update(Buffer.from(text, 'utf8')), c.final()]).toString('base64');
}
function neEncrypt(payload) {
  let key = '';
  for (let i = 0; i < 16; i++) key += NE_BASE62[randomInt(NE_BASE62.length)];
  const params = neAes(neAes(JSON.stringify(payload), NE_PRESET_KEY), key);
  const rev = Buffer.from(key.split('').reverse().join(''), 'utf8');
  const encSecKey = publicEncrypt(
    { key: NE_PUBLIC_KEY, padding: constants.RSA_NO_PADDING },
    Buffer.concat([Buffer.alloc(128 - rev.length, 0), rev])
  ).toString('hex');
  return { params, encSecKey };
}
async function neWeapi(path, payload) {
  const body = new URLSearchParams({ ...neEncrypt(payload), csrf_token: '' }).toString();
  const r = await fetchJson(`https://music.163.com/weapi${path}`, {
    method: 'POST',
    headers: {
      'User-Agent': UA_MOBILE,
      Referer: 'https://music.163.com',
      'Content-Type': 'application/x-www-form-urlencoded',
      Cookie: 'os=pc; appver=8.10.35',
    },
    body,
  });
  return r.json;
}
// 与 NeteaseSongParser.parseSearchResult 同款字段读取
function neSongFromRaw(s) {
  const artists = s.artists || s.ar || [];
  const album = s.album || s.al || {};
  return {
    id: s.id,
    name: s.name || '',
    artist: artists.map((a) => a.name).filter(Boolean).join(' / ') || '未知',
    cover: album.picUrl || album.pic || null,
    duration: s.duration ?? s.dt ?? 0,
  };
}

async function verifyNetease() {
  console.log('\n== 网易云：/search/get(type=1) + /v3/song/detail 封面补齐 ==');
  const s = await neWeapi('/search/get', { s: KEYWORD, type: '1', limit: '5', offset: '0' });
  const rawSongs = s?.result?.songs || [];
  check('搜索返回 result.songs 非空', rawSongs.length > 0, `got ${rawSongs.length}`);
  const before = neSongFromRaw(rawSongs[0] || {});
  check('旧接口 album 无 picUrl（需补齐）', !before.cover, `album.picUrl=${before.cover}`);

  const ids = rawSongs.map((x) => x.id).filter((x) => x > 0);
  const detail = await neWeapi('/v3/song/detail', {
    c: JSON.stringify(ids.map((id) => ({ id }))),
    ids: JSON.stringify(ids),
  });
  const covers = new Map();
  for (const d of detail?.songs || []) {
    const url = d?.al?.picUrl || d?.album?.picUrl || '';
    if (d.id > 0 && url) covers.set(d.id, url);
  }
  const withCover = rawSongs.filter((x) => covers.has(x.id));
  check('v3/song/detail 覆盖到搜索结果', withCover.length > 0, `${withCover.length}/${rawSongs.length} 首补到封面`);
  check('补齐后的封面为 https 链接', [...covers.values()].every((u) => u.startsWith('https://')), covers.values().next().value || '');

  const p = await neWeapi('/search/get', { s: '周杰伦', type: '1000', limit: '3', offset: '0' });
  const pl = p?.result?.playlists?.[0];
  check('歌单搜索返回 coverImgUrl/creator.nickname', !!pl && !!pl.coverImgUrl && !!pl.creator?.nickname, pl?.name);
  const a = await neWeapi('/search/get', { s: '周杰伦', type: '100', limit: '3', offset: '0' });
  const ar = a?.result?.artists?.[0];
  check('歌手搜索返回 id/name/picUrl', !!ar && !!ar.id && !!ar.name && !!(ar.picUrl || ar.img1v1Url), ar?.name);
}

// ============================== QQ 音乐（musicu, 匿名 uin=0） ==============================
async function verifyQq() {
  console.log('\n== QQ音乐：musicu search_type=7/3/1（匿名 uin=0，空结果重试 3 次 350ms×attempt） ==');
  const param = (query, searchType, num = 10) => ({
    comm: { ct: '19', cv: '1859', uin: '0', format: 'json' },
    req: {
      module: 'music.search.SearchCgiService',
      method: 'DoSearchForQQMusicDesktop',
      param: { num_per_page: String(num), page_num: '1', query, search_type: searchType },
    },
  });
  let code = null;
  let lastData = null;
  for (let attempt = 0; attempt < 3; attempt++) {
    const r = await fetchJson('https://u.y.qq.com/cgi-bin/musicu.fcg', {
      method: 'POST',
      headers: { 'User-Agent': UA_DESKTOP, Referer: 'https://y.qq.com/', 'Content-Type': 'application/json' },
      body: JSON.stringify(param(KEYWORD, 7)),
    });
    code = r.json?.req?.code ?? 0;
    lastData = r.json?.req?.data;
    const list = lastData?.body?.song?.list || [];
    if (list.length > 0) break;
    if (attempt < 2) await new Promise((res) => setTimeout(res, 350 * (attempt + 1)));
  }
  if (code === 2001) {
    console.log('  SKIP  QQ 要求登录（req.code=2001，已知出口 IP 风控）；App 端会在空态展示可读提示');
    return;
  }
  const list = lastData?.body?.song?.list || [];
  check('歌曲搜索 body.song.list 非空', list.length > 0, `code=${code}, n=${list.length}`);
  const mid = list[0]?.mid;
  check('歌曲条目含 mid/name/singer/album', !!mid && !!list[0]?.name && Array.isArray(list[0]?.singer) && list[0]?.album?.mid, list[0]?.name);
  const plr = await fetchJson('https://u.y.qq.com/cgi-bin/musicu.fcg', {
    method: 'POST',
    headers: { 'User-Agent': UA_DESKTOP, Referer: 'https://y.qq.com/', 'Content-Type': 'application/json' },
    body: JSON.stringify(param('周杰伦', 3)),
  });
  check('歌单搜索 body.songlist.list 非空', (plr.json?.req?.data?.body?.songlist?.list || []).length > 0);
  const arr = await fetchJson('https://u.y.qq.com/cgi-bin/musicu.fcg', {
    method: 'POST',
    headers: { 'User-Agent': UA_DESKTOP, Referer: 'https://y.qq.com/', 'Content-Type': 'application/json' },
    body: JSON.stringify(param('周杰伦', 1)),
  });
  check('歌手搜索 body.singer.list 非空', (arr.json?.req?.data?.body?.singer?.list || []).length > 0);
}

// ============================== 酷狗（匿名 web API） ==============================
async function verifyKugou() {
  console.log('\n== 酷狗：search/singer（裸数组）+ search/song + singer/song ==');
  const hdr = { 'User-Agent': UA_DESKTOP, Referer: 'https://www.kugou.com/' };
  const s = await fetchJson(
    `https://songsearch.kugou.com/song_search_v2?keyword=${encodeURIComponent(KEYWORD)}&page=1&pagesize=5&platform=WebFilter&format=json`,
    { headers: hdr }
  );
  const info = s.json?.data?.lists || [];
  const hashOf = (x) => x?.SQFileHash || x?.HQFileHash || x?.FileHash || '';
  check('歌曲搜索 data.lists 非空且含 FileHash/SongName/Duration(秒)', info.length > 0 && !!hashOf(info[0]) && !!info[0]?.SongName && info[0]?.Duration > 0, info[0]?.SongName);
  check('歌曲时长单位为秒（×1000 转毫秒 < 1 小时）', info[0]?.Duration > 0 && info[0]?.Duration < 3600, `${info[0]?.Duration}s`);

  const p = await fetchJson(
    `http://mobilecdnbj.kugou.com/api/v3/search/special?keyword=${encodeURIComponent('周杰伦')}&page=1&pagesize=3&showtype=1&version=9108`,
    { headers: hdr }
  );
  const pl = p.json?.data?.info?.[0];
  check('歌单搜索 data.info 含 specialid/specialname', (p.json?.data?.info || []).length > 0 && !!pl?.specialid && !!pl?.specialname, pl?.specialname);

  const a = await fetchJson(
    `http://mobilecdnbj.kugou.com/api/v3/search/singer?keyword=${encodeURIComponent('周杰伦')}&page=1&pagesize=3&showtype=1&version=9108`,
    { headers: hdr }
  );
  const arr = Array.isArray(a.json?.data) ? a.json.data : a.json?.data?.info || [];
  check('歌手搜索 data 为裸数组（KugouApi 已兼容）', arr.length > 0 && !!arr[0]?.singerid && !!arr[0]?.singername, arr[0]?.singername);
  const sid = arr[0]?.singerid;
  const songs = await fetchJson(
    `http://mobilecdnbj.kugou.com/api/v3/singer/song?singerid=${sid}&page=1&pagesize=3&sort=1&version=9108`,
    { headers: hdr }
  );
  const sg = songs.json?.data?.info || [];
  const first = sg[0] || {};
  check('歌手歌曲 data.info 非空，filename 可拆「歌手 - 歌名」', sg.length > 0 && first.filename?.includes(' - '), first.filename);
  check('歌手歌曲 duration 为秒、hash 存在', first.duration > 0 && first.duration < 3600 && !!first.hash, `${first.duration}s`);
}

// ============================== 汽水（qishui-music-api 匿名协议） ==============================
const QS_UA = 'LunaOpenSDK/1.0.10';
const QS_PREFIX = '/api/luna/v1/platform';
const QS_COMMON = {
  aid: '765213', app_id: '765213', app_name: 'byte_autoservice_lite', version_code: '100010',
  version_name: '1.0.10', channel: 'bydSong', sdk_aid: '753999', caller_name: 'luna_open_sdk',
  sdk_version_code: '100000100', sdk_version_name: '0.0.1', sdk_channel: 'Test',
  vehicle_type: 'BYD', device_brand: 'BYD', device_type: 'BYD', device_platform: 'android',
  resolution: '1920x1080', os_version: '13', ac: 'wifi',
};
const qsDeviceId = (BigInt('0x' + randomBytes(8).toString('hex')) % 9000000000000000000n + 1000000000000000000n).toString();
function qsQuery(host, path, extras = {}) {
  const us = new URLSearchParams(QS_COMMON);
  us.set('device_id', qsDeviceId);
  us.set('did', qsDeviceId);
  us.set('iid', qsDeviceId);
  us.set('vehicle_id', `qishui-${qsDeviceId}`);
  us.set('_timestamp', String(Math.floor(Date.now() / 1000)));
  us.set('_nonce', String(randomInt(65536)));
  for (const [k, v] of Object.entries(extras)) us.set(k, v);
  return `${host}${QS_PREFIX}${path}?${us}`;
}
// 与 QishuiApi.qishuiImageUrl 同款
function qsImage(raw) {
  if (typeof raw === 'string') return raw.startsWith('https://') ? raw : null;
  if (raw && typeof raw === 'object') {
    const urls = raw.urls || [];
    const url = urls.find((u) => typeof u === 'string' && u.startsWith('https://'));
    if (!url) return null;
    if (raw.uri && url.endsWith('/')) {
      const suffix = raw.template_prefix ? `~${raw.template_prefix}-image.image` : '';
      return url + raw.uri + suffix;
    }
    return url;
  }
  return null;
}
// 与 QishuiApi.qishuiLyricToLrc 同款
function qsLyricToLrc(content) {
  if (!content) return null;
  const lines = [];
  for (const raw of content.split(/\r?\n/)) {
    const line = raw.trim();
    const lm = /^\[(\d+),(\d+)\](.*)$/.exec(line);
    if (!lm) continue;
    const start = Number(lm[1]);
    let text = '';
    for (const m of lm[3].matchAll(/<(\d+),(\d+),\d+>([^<]*)/g)) text += m[3];
    const trimmed = text.trim();
    if (!trimmed) continue;
    const total = Math.floor(start / 1000);
    const mm = String(Math.floor(total / 60)).padStart(2, '0');
    const ss = String(total % 60).padStart(2, '0');
    const cs = String(Math.floor((start % 1000) / 10)).padStart(2, '0');
    lines.push(`[${mm}:${ss}.${cs}]${trimmed}`);
  }
  return lines.length ? lines.join('\n') : null;
}

async function verifyQishui() {
  console.log('\n== 汽水：token → /search/(track|playlist) → /playlist/detail/ → /media/mget/(歌词) ==');
  const tok = await fetchJson(qsQuery('https://open.qishui.com', '/client/token/get/', { trigger_type: 'cold_start' }), {
    headers: { 'User-Agent': QS_UA },
  });
  const token = tok.json?.client_token;
  check('匿名换取 client_token 成功', typeof token === 'string' && token.length > 0);
  const post = (path, body) =>
    fetchJson(qsQuery('https://open.douyin.com', path), {
      method: 'POST',
      headers: { 'User-Agent': QS_UA, 'Content-Type': 'application/json', 'access-token': token },
      body: JSON.stringify({ ...body, common_params: {} }),
    });

  const sid = crypto.randomUUID();
  const searchBase = (q, type) => ({
    q, cursor: '0', search_id: sid, from_search_id: sid, search_method: 'input',
    search_type: type, search_scene: 'normal', scene_name: 'search', ab_param: '', last_viewed_media: {},
  });
  const sr = (await post('/search/', searchBase(KEYWORD, 'track'))).json;
  const groups = sr?.data?.result_groups || [];
  const tg = groups.find((g) => g.id === 'tracks') || groups[0];
  const items = tg?.data || [];
  check('歌曲搜索 result_groups[tracks].data 非空', items.length > 0, `n=${items.length}`);
  const track = items[0]?.entity?.track;
  const base = track?.base_info || {};
  const cover = qsImage(track?.display_info?.cover_url);
  const artists = (track?.related_info?.artist_links || []).map((a) => a.name).filter(Boolean);
  check('track 含 19 位 base_info.id / name / duration_ms', /^\d{19}$/.test(String(base.id)) && !!base.name && base.duration_ms > 0, `${base.id} | ${base.name} | ${base.duration_ms}ms`);
  check('artist_links / album_link 可读', artists.length > 0 && !!track?.related_info?.album_link?.name, `${artists.join(' / ')} | ${track?.related_info?.album_link?.name}`);
  check('cover_url 解析为 https 图片（含 ~tplv 后缀）', !!cover && cover.startsWith('https://'), cover || '');

  const pr = (await post('/search/', searchBase('周杰伦', 'playlist'))).json;
  const pgroups = pr?.data?.result_groups || [];
  const pg = pgroups.find((g) => g.id === 'playlists') || pgroups[0];
  const pl = pg?.data?.[0]?.entity?.playlist;
  check(
    '歌单搜索：base_info.id/title + owner.nickname + track_cnt',
    !!pl?.base_info?.id && !!(pl?.base_info?.title || pl?.base_info?.name) && !!pl?.relation_info?.owner?.nickname,
    `${pl?.base_info?.title} · ${pl?.relation_info?.owner?.nickname} · ${pl?.resource_cnt?.track_cnt} 首`
  );

  const dr = (await post('/playlist/detail/', { playlist_id: String(pl.base_info.id), owner_id: '', count: 100, cursor: '0', type: null })).json;
  const ents = dr?.data?.media_entities || [];
  const dTrack = ents[0]?.track_entity;
  check('歌单详情 media_entities[].track_entity 可解析', ents.length > 0 && !!dTrack?.base_info?.id, `n=${ents.length}`);

  const mr = (await post('/media/mget/', { media_list: [{ id: String(base.id), type: 'track' }], card_context: {} })).json;
  const m0 = (mr?.data?.media_list || []).find((m) => m?.track_entity);
  const lyricInfo = m0?.track_entity?.display_info?.lyric_info || {};
  const content = lyricInfo?.lyric_entity?.content || lyricInfo?.content || '';
  const lrc = qsLyricToLrc(content);
  check('/media/mget/ 取到逐字歌词并转 LRC', !!lrc, lrc ? lrc.split('\n').slice(0, 3).join(' | ') : 'no lyric');

  // 坏 token → 应返回 err_no=28001008（QishuiApi 据此清缓存重取一次）
  const bad = await fetchJson(qsQuery('https://open.douyin.com', '/search/'), {
    method: 'POST',
    headers: { 'User-Agent': QS_UA, 'Content-Type': 'application/json', 'access-token': 'invalid-token' },
    body: JSON.stringify({ ...searchBase('x', 'track'), common_params: {} }),
  });
  check('坏 token 返回可识别的过期码（28001008/10007）', [28001008, 10007, 28001003].includes(bad.json?.err_no), `err_no=${bad.json?.err_no}`);
}

// ============================== main ==============================
const runners = { netease: verifyNetease, qq: verifyQq, kugou: verifyKugou, qishui: verifyQishui };
const targets = only === 'all' ? Object.keys(runners) : only.split(',');
for (const t of targets) {
  if (!runners[t]) {
    console.log(`unknown source: ${t}`);
    process.exit(2);
  }
  try {
    await runners[t]();
  } catch (e) {
    failed++;
    console.log(`  FAIL  ${t} 执行异常: ${e?.message || e}`);
  }
}
console.log(`\n== 结果：${failed === 0 ? 'ALL PASS' : failed + ' FAILED'} ==`);
process.exit(failed === 0 ? 0 : 1);