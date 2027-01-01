'use strict';
const $=s=>document.querySelector(s);
const all=s=>document.querySelectorAll(s);
const dict=makeDictionary(YUYAN.phrases);
const hints=makeHints(YUYAN.hints);
const featured=['路上注意安全','生日快乐','早点休息','好久不见','明天见','我也是','祝你生日快乐','没问题'];
const byText=s=>dict.find(row=>row.text===s);
let target=byText(featured[0]), layout=9, code='', answer='', expected='';
let playing=false, timer=0, toast=0, taps=0;
const shareRoot='https://wisdomjonothan.github.io/Yuyan/';
function button(label, action) {
  const btn=document.createElement('button');
  btn.type='button';btn.textContent=label;btn.onclick=action;
  return btn;
}
function tell(s) {
  clearTimeout(toast); $('#toast').textContent=s;
  toast=setTimeout(()=>$('#toast').textContent='',2300);
}
function finish(row) {
  stop();
  answer=row.text;
  render();
}
function stop() {
  clearTimeout(timer);playing=false;
  $('#auto span').textContent='演示一遍';
  $('#auto use').setAttribute('href','#play');
}
function start() {
  stop();code='';answer='';taps=0;
  expected=route(dict,target,layout);
  render();
}
function animateKey(key) {
  const el=$('[data-key="'+key+'"]');
  if(!el)return;
  el.classList.add('down');setTimeout(()=>el.classList.remove('down'),165);
}
function press(key,automatic=false) {
  if(!automatic && (playing||answer))start();
  if(key==='back') {code=code.slice(0,-1);taps++;}
  else if(key==='clear') {start();return;}
  else if(key==='ok') {
    const first=matches(dict,code,layout)[0];
    if(first)finish(first);else tell('再输入几个声母试试');
    return;
  } else {
    if(code.length>=40)return;
    if(layout===9 && /[a-z]/.test(key))key=digits(key);
    if(!(layout===9?/^[2-9]$/:/^[a-z]$/).test(key))return;
    code+=key;taps++;
  }
  animateKey(key);render();
}
function render() {
  const ok=answer===target.text;
  $('#target').textContent=target.text;
  $('#target').classList.toggle('long',target.text.length>6);
  const exact=expected===target[layout][0];
  $('#intro').textContent=answer?(ok?'打对了！':'已选短句'):(exact?'试试只打声母':'试试这组简码');
  const parts=[...expected].map((c,i)=>{
    const el=document.createElement('span');el.textContent=c.toUpperCase();
    if(code[i])el.className=code[i]===c?'hit':'wrong';
    return el;
  });
  $('#sequence').replaceChildren(...parts);
  const full=target.full.length;
  $('#explanation').textContent=ok
    ? '用了 '+taps+' 键'+(full>taps?'，比全拼少按 '+(full-taps)+' 键':'')+'，另点选一次。'
    :expected?'全拼 '+full+' 键，'+(exact?'简拼':'简码')+' '+expected.length+' 键。':'换个布局试试这句';
  const text=$('#typed');text.className=answer?'done':code?'':'blank';
  text.textContent=answer||code||(layout===9?'点数字键，或用实体键盘输入':'输入字母，试试拼音首字母');
  text.scrollLeft=text.scrollWidth;
  const list=$('#suggestions');
  list.replaceChildren();
  if (answer) {
    list.append(button(ok?'再来一句':'重新试试',()=>ok?another():start()));
    list.append(button('复制短句',()=>copy(answer,'已复制短句')));
  } else {
    const offers=matches(dict,code,layout);
    if(offers.length)offers.forEach(item=>list.append(button('续 '+item.text,()=>finish(item))));
    else list.textContent=!code?'找到目标短句后，点击「续」确认':
      expected.startsWith(code)?'继续输入高亮的按键':'暂未匹配，可退格或查一句简拼';
  }
  all('[data-key]').forEach(el=>el.classList.toggle('next',!answer && expected.startsWith(code) && el.dataset.key===expected[code.length]));
}
function keyboard() {
  const pad=$('#keys');pad.replaceChildren();pad.className=layout===26?'letters':'';
  const insert=(label,key,cls='')=>{
    const el=button(label,()=>press(key));
    el.dataset.key=key;el.className=cls;pad.append(el);return el;
  };
  if(layout===9) {
    ['清空','ABC','DEF','GHI','JKL','MNO','PQRS','TUV','WXYZ'].forEach((s,i)=>{
      if(!i){insert(s,'clear','func');return;}
      const el=insert(String(i+1),String(i+1));
      const small=document.createElement('small');small.textContent=s;el.append(small);
    });
  } else for(const c of 'qwertyuiopasdfghjklzxcvbnm')insert(c.toUpperCase(),c);
  const erase=insert('','back','func');erase.setAttribute('aria-label','退格');
  erase.innerHTML='<svg><use href="#erase"/></svg>';
  if(layout===26)insert('清空','clear','func');
  insert('空格','ok','func');
  insert('确认','ok','accept');
  all('[data-mode]').forEach(el=>el.setAttribute('aria-pressed',Number(el.dataset.mode)===layout));
  start();
}
function choose(row) {
  if(!row || (!route(dict,row,layout) && !route(dict,row,layout===9?26:9))){
    tell('这句没有可用的试打简码，已保留当前短句');return;
  }
  target=row;
  if(!route(dict,row,layout))layout=layout===9?26:9;
  keyboard();
}
function another() {
  choose(byText(featured[(featured.indexOf(target.text)+1)%featured.length]));
}
$('#another').onclick=another;$('#reset').onclick=start;
all('[data-mode]').forEach(el=>el.onclick=()=>{
  layout=Number(el.dataset.mode);
  if(!route(dict,target,layout)){target=byText(featured[0]);tell('这句在此布局没有可选简码，已切换示例');}
  keyboard();
});
all('[data-skin]').forEach(el=>el.onclick=()=>{
  $('#playground').classList.toggle('mist',el.dataset.skin==='mist');
  all('[data-skin]').forEach(b=>b.setAttribute('aria-pressed',b===el));
});
$('#auto').onclick=()=>{
  if(playing){start();return;}
  start();playing=true;$('#auto span').textContent='停止演示';
  $('#auto use').setAttribute('href','#shuffle');
  function next() {
    if(code.length<expected.length){press(expected[code.length],true);timer=setTimeout(next,code.length===expected.length?940:420);}
    else {const row=matches(dict,code,layout).find(r=>r.text===target.text);if(row)finish(row);else stop();}
  }
  next();
};
document.addEventListener('keydown',e=>{
  if(e.isComposing||e.altKey||e.ctrlKey||e.metaKey||$('dialog[open]')||e.target.closest('input,textarea,[contenteditable]'))return;
  if($('#playground').getBoundingClientRect().bottom<80)return;
  let key=e.key.toLowerCase();
  if(key==='backspace')key='back';
  else if(key==='escape')key='clear';
  else if(key===' '||key==='enter'){
    if(e.target.closest('button,a') && !(code && !answer && e.target.closest('#keys')))return;
    key='ok';
  } else if(!/^[a-z]$/.test(key) && !(layout===9&&/^[2-9]$/.test(key)))return;
  e.preventDefault();press(key);
});
async function copy(s,message) {
  try {await navigator.clipboard.writeText(s);tell(message);}
  catch {
    const area=$('#copybox textarea');area.value=s;$('#copybox').showModal();area.select();
  }
}
$('#copybox button').onclick=()=>$('#copybox').close();
$('#share').onclick=()=>copy('「'+target.text+'」用'+(layout===9?'九键':'26 键')+'，你能按几下打出来？ '+shareRoot+'#'+layout+'-'+target.id,'已复制试打链接');
function fromLink() {
  const parts=/^#(9|26)-(\d{1,4})$/.exec(location.hash);
  if(!parts || !dict[Number(parts[2])])return;
  layout=Number(parts[1]);choose(dict[Number(parts[2])]);
}
window.addEventListener('hashchange',fromLink);
const lookup=$('#lookup');
const routes={9:new Map(),26:new Map()};
function find(limit=40) {
  const q=$('#search').value.trim().toLowerCase().replace(/[\s']/g,'');
  const found=$('#found');
  const list=[];
  for (const r of dict) {
    if(q && !r.text.includes(q) && ![...r[9],...r[26]].some(s=>s.includes(q)))continue;
    const cache=routes[layout];
    if(!cache.has(r.id))cache.set(r.id,route(dict,r,layout));
    const keys=cache.get(r.id);
    if(!keys)continue;
    if(list.length>=limit){
      list.push(button('再看 40 条',()=>find(limit+40)));
      break;
    }
    const el=button(r.text,()=>{lookup.close();choose(r);});
    const small=document.createElement('small');
    small.textContent=keys.toUpperCase();el.append(small);list.push(el);
  }
  found.replaceChildren(...list);
  if(limit===40)found.scrollTop=0;
  if(!list.length) {
    found.textContent='没有匹配的试打简码。';
    const text=$('#search').value.trim();
    if(text)found.append(button('用这句话做个人简码',()=>{
      lookup.close();$('#phrase').value=text;$('#shortcut').value='';
      $('#phrase').dispatchEvent(new Event('input'));
      $('#suggest').click();$('#phrases').scrollIntoView({block:'center'});
    }));
  }
}
$('#browse').onclick=()=>{stop();$('#search').value='';lookup.showModal();find();$('#search').focus();};
$('#close').onclick=()=>lookup.close();$('#search').oninput=()=>find();
const groups=[
  ['huifu',['回复','恢复'],['运动后体力','请及时']],
  ['lianxi',['联系','练习'],['坚持书法','有空主动']],
  ['shijian',['时间','事件'],['发生了重大','快到下班']]
];
let group;
function rank() {
  const prefix=$('#before').value.trim();
  $('#before').style.width=Math.max(1,Math.min(12,prefix.length+.3))+'em';
  const rows=group[1].map(t=>[t,transition(hints,prefix,t)]).sort((a,b)=>b[1]-a[1]);
  const tie=rows[0][1]===rows[1][1];
  const elems=rows.map(([t],i)=>{
    const el=document.createElement(i||tie?'span':'b');el.textContent=(tie?'':(i+1)+'  ')+t;return el;
  });
  const note=document.createElement('small');note.textContent=tie?'当前前文未区分':'本地联想排序';
  $('#ranked').replaceChildren(...elems,note);
  all('#examples button').forEach(el=>el.setAttribute('aria-pressed',el.dataset.prefix===prefix));
}
function pair(item) {
  group=item;
  $('#py').textContent=item[0];
  $('#examples').replaceChildren(...item[2].map(s=>{
    const el=button(s+'…',()=>{$('#before').value=s;rank();});el.dataset.prefix=s;return el;
  }));
  all('.pairs button').forEach(b=>b.setAttribute('aria-pressed',b.textContent===item[0]));
  $('#before').value=item[2][0];rank();
}
for (const item of groups) $('.pairs').append(button(item[0],()=>pair(item)));
$('#before').oninput=rank;
const v=YUYAN.version;
const win=YUYAN.windowsVersion||v;
const base=version=>'https://github.com/WisdomJonothan/Yuyan/releases/download/v'+version+'/';
all('[data-file]').forEach(el=>{
 const version=el.dataset.file.startsWith('Windows-')?win:v;
 el.href=base(version)+'Yuyan-'+version+'-'+el.dataset.file;
});
$('#checksum').href=base(v)+'SHA256SUMS.txt';
$('#windows-checksum').href=base(win)+'SHA256SUMS.txt';
keyboard();fromLink();pair(groups[0]);
