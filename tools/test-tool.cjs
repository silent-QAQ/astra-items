const fs = require('fs');
const vm = require('vm');

const html = fs.readFileSync(require('path').join(__dirname, 'item-generator.html'), 'utf8');
const match = html.match(/<script>([\s\S]*?)<\/script>/);
if (!match) throw new Error('script not found');
let code = match[1];
code = code.replace('  bindEvents();\n  loadDemo();',
  '  window.__test = { toYaml, parseYaml, evalMath, applyFormulas, renderMC, validate, state, addItem, makeItem, loadDemo, seededRandom, stripColor, colorBar, insertAtCursor, COLOR_CODES };\n  bindEvents();\n  loadDemo();');

function makeEl() {
  const el = {
    value: '', textContent: '', innerHTML: '', className: '', disabled: false,
    style: {}, dataset: {}, files: null, checked: false,
    selectionStart: 0, selectionEnd: 0, __lastEvent: null,
    onclick: null, oninput: null, onchange: null, ondblclick: null, onkeydown: null,
    classList: { add() {}, remove() {}, toggle() {}, contains() { return false; } },
    addEventListener() {}, removeEventListener() {}, appendChild() {}, remove() {}, select() {},
    click() {}, focus() { this.focused = true; }, closest() { return null; }, getAttribute() { return null; },
    setSelectionRange(start, end) { this.selectionStart = start; this.selectionEnd = end; },
    dispatchEvent(event) { this.__lastEvent = event.type; return true; },
    setAttribute() {}, insertBefore() {}, querySelector() { return makeEl(); },
    querySelectorAll() { return []; }
  };
  return el;
}

const cache = new Map();
const sandbox = {
  console,
  window: {},
  document: {
    querySelector(sel) { if (!cache.has(sel)) cache.set(sel, makeEl()); return cache.get(sel); },
    getElementById(id) {
      if (!String(id).startsWith('f-')) return null;
      const key = '#' + id;
      if (!cache.has(key)) cache.set(key, makeEl());
      return cache.get(key);
    },
    querySelectorAll() { return []; },
    createElement() { return makeEl(); },
    addEventListener() {},
    body: makeEl()
  },
  navigator: { clipboard: { writeText: async () => {} } },
  Blob: class { constructor(parts) { this.parts = parts; } },
  URL: { createObjectURL: () => 'blob:x', revokeObjectURL() {} },
  FileReader: class { readAsText() {} },
  confirm: () => true,
  alert: () => {},
  setTimeout, clearTimeout,
  Event: class { constructor(type, init) { this.type = type; this.bubbles = !!(init && init.bubbles); } },
  Math, Date, JSON, Number, String, Boolean, Array, Object, parseInt, parseFloat, isNaN, RegExp, Error
};
sandbox.window = sandbox;
sandbox.globalThis = sandbox;

vm.runInNewContext(code, sandbox, { filename: 'item-generator.html' });

const api = sandbox.window.__test;
let passed = 0;
const failures = [];
function check(label, condition) {
  if (condition) { passed++; return; }
  failures.push(label);
  console.log('FAIL: ' + label);
}

// --- 初始示例
check('示例有 2 个物品', api.state.items.length === 2);
check('示例 key', api.state.items.map(i => i.key).join(',') === 'king_sword,bandit_tunic');
check('无校验错误', api.validate().filter(i => i.level === 'error').length === 0);

// --- 数学表达式
check('evalMath 1+2*3', api.evalMath('1+2*3') === 7);
check('evalMath (1+2)*3', api.evalMath('(1+2)*3') === 9);
check('evalMath 2^3', api.evalMath('2^3') === 8);
check('evalMath 10/4', api.evalMath('10/4') === 2.5);
check('evalMath -3+11', api.evalMath('-3+11') === 8);
let threw = false;
try { api.evalMath('1+'); } catch (e) { threw = true; }
check('非法表达式抛错', threw);

// --- 随机替换（确定性种子）
check('表达式替换 5+2', api.applyFormulas('[5+2]%', () => 0.5) === '7%');
const r1 = api.applyFormulas('[10~20]', api.seededRandom(42));
const r2 = api.applyFormulas('[10~20]', api.seededRandom(42));
check('同种子结果稳定', r1 === r2 && Number(r1) >= 10 && Number(r1) <= 20);
const values = new Set();
for (let i = 0; i < 60; i++) values.add(api.applyFormulas('[10~20]', api.seededRandom(i + 1)));
check('不同种子有差异', values.size > 3);
check('非表达式原样保留', api.applyFormulas('%player_name% 的剑', () => 0.5) === '%player_name% 的剑');

// --- 颜色渲染
check('颜色码渲染', api.renderMC('&6Hi').includes('color:#FFAA00'));
check('十六进制颜色', api.renderMC('&#12ab34X').includes('color:#12ab34'));
check('粗体', api.renderMC('&lB').includes('font-weight:700'));
check('转义 HTML', api.renderMC('<b>').includes('&lt;b&gt;'));
check('stripColor', api.stripColor('&6王者之剑').trim() === '王者之剑');

// --- YAML 导出
const yaml = api.toYaml();
const out = require('path').join(require('os').tmpdir(), 'ait-items.yml');
fs.writeFileSync(out, yaml);
check('YAML 包含 next-aid', /^next-aid: \d+$/m.test(yaml));
check('YAML 包含两条物品', (yaml.match(/^- aid: /gm) || []).length === 2);
check('YAML 引号包裹字符串', yaml.includes("key: 'king_sword'"));
check('YAML 保留公式', yaml.includes("[10~20]"));
check('YAML 空 lore 用 []', !yaml.includes("lore:\n  - ''"));

// --- 导入往返
const roundtrip = api.parseYaml(yaml);
check('往返数量一致', roundtrip.length === 2);
check('往返 key 一致', roundtrip.map(i => i.key).join(',') === 'king_sword,bandit_tunic');
check('往返展示名一致', roundtrip[0].displayName === '&6&l王者之剑');
check('往返 Lore 一致', JSON.stringify(roundtrip[0].lore) === JSON.stringify(api.state.items[0].lore));
check('往返有效期一致', roundtrip[1].expireAt === api.state.items[1].expireAt);
check('往返 aid 一致', roundtrip.map(i => i.aid).join(',') === '1,2');

// --- 新建与 next-aid
const added = api.addItem({ key: 'test_sword', material: 'IRON_SWORD', displayName: '&b测试剑', amount: 3 });
check('新物品 aid 递增', added.aid === 3);
const yaml2 = api.toYaml();
check('next-aid 递增', /^next-aid: 4$/m.test(yaml2));
check('新物品写入 YAML', yaml2.includes("key: 'test_sword'"));

// --- 校验
api.state.items[0].aid = 3;
check('重复 aid 报错', api.validate().some(i => i.level === 'error' && i.text.includes('aid 重复')));
api.state.items[0].aid = 1;
api.state.items[2].material = 'NOT_A_BLOCK';
check('未知材质提醒', api.validate().some(i => i.level === 'warn' && i.text.includes('材质')));
api.state.items[2].material = 'IRON_SWORD';
check('修正后无错误', api.validate().filter(i => i.level === 'error').length === 0);

// --- 颜色快捷插入
const bar = api.colorBar('f-name');
check('色板含 16 个颜色', (bar.match(/data-target="f-name" data-insert="&amp;[0-9a-f]"/g) || []).length === 16);
check('色板含格式按钮', bar.includes('data-insert="&amp;l"') && bar.includes('data-insert="&amp;r"'));
check('色板含 HEX 取色器', bar.includes('data-hex-for="f-name"') && bar.includes('data-hex-insert="f-name"'));

const nameEl = sandbox.document.getElementById('f-name');
nameEl.value = 'abc';
nameEl.selectionStart = 3;
nameEl.selectionEnd = 3;
api.insertAtCursor('f-name', '&6');
check('末尾插入颜色', nameEl.value === 'abc&6');
check('插入后光标在末尾', nameEl.selectionStart === 5);
check('插入触发 input 事件', nameEl.__lastEvent === 'input');

nameEl.value = 'abc';
nameEl.selectionStart = 1;
nameEl.selectionEnd = 1;
api.insertAtCursor('f-name', '&l');
check('中间插入格式码', nameEl.value === 'a&lbc');

nameEl.value = 'abc';
nameEl.selectionStart = 1;
nameEl.selectionEnd = 2;
api.insertAtCursor('f-name', '&c');
check('有选区时保留选区文本', nameEl.value === 'a&cbc');
check('插入未知目标返回 false', api.insertAtCursor('no-such-field', '&6') === false);

// 插入的代码能进入导出 YAML
const savedName = api.state.items[0].displayName;
api.state.items[0].displayName = '&6&l王者之剑&r';
const yaml3 = api.toYaml();
check('颜色码写入 YAML', yaml3.includes("display-name: '&6&l王者之剑&r'"));
api.state.items[0].displayName = savedName;

// 输出最终 YAML 供端到端验证
fs.writeFileSync(out, api.toYaml());

// 点击色板的接线（放在最后，syncForm 会用空桩字段覆盖状态，不影响已写出的文件）
const editorEl = cache.get('#editor');
const swatch = { dataset: { target: 'f-name', insert: '&6' } };
const fakeEvent = { target: { closest: sel => sel.indexOf('button[data-insert]') === 0 ? swatch : null } };
nameEl.value = 'ab';
nameEl.selectionStart = 2;
nameEl.selectionEnd = 2;
editorEl.onclick(fakeEvent);
check('点击色板写入输入框', nameEl.value === 'ab&6');

console.log('YAML 输出: ' + out);
console.log('passed=' + passed + ', failed=' + failures.length);
if (failures.length) process.exit(1);
