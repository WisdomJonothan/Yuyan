'use strict';
// The table order, mixed codes and prefix thresholds match mobile/ios/Chat.hpp.
// This isolates the short-phrase lookup, without the ordinary candidate filter.
function digits(py) {
  return py.replace(/[a-z]/g, c => '22233344455566677778889999'[c.charCodeAt(0)-97]);
}
function makeDictionary(tsv) {
  return tsv.trim().split(/\r?\n/).map((row, id) => {
    const [text, py] = row.split('\t');
    const parts = py.split("'");
    const initials = parts.map(s => s[0]).join('');
    const full = parts.join('');
    const codes = [initials, parts[0]+initials.slice(1), full];
    return {id,text,full,initials,parts,26:codes,9:codes.map(digits)};
  });
}
function matches(dictionary, code, layout) {
  if (code.length < 3) return [];
  const results = [];
  for (let mode=0; mode<3; mode++) {
    for (const item of dictionary) {
      const key=item[layout][mode];
      if (mode<2 ? key!==code : key.length<=code.length || !key.startsWith(code)) continue;
      if (!results.some(other => other.text===item.text)) results.push(item);
      if (results.length===2) return results;
    }
  }
  return results;
}
// A rarer phrase may not appear among the first two initial matches.
// Only teach shortcuts that can actually surface the chosen word.
function route(dictionary,item,layout) {
  const visible=code=>matches(dictionary,code,layout).some(r=>r.text===item.text);
  for (const key of item[layout].slice(0,2)) if(visible(key)) return key;
  const full=item[layout][2];
  for(let length=3;length<full.length;length++) if(visible(full.slice(0,length))) return full.slice(0,length);
  return '';
}
function makeHints(tsv) {
  return new Map(tsv.trim().split(/\r?\n/).map(line=>{
    const [prefix,...words]=line.split('\t');
    return [prefix,words.map(item=>item.split('='))];
  }));
}
// Android Decoder.transition: longest context first, partial matches get 70%.
function transition(hints, prefix, text) {
  for (let n=Math.min(4,prefix.length);n>0;n--) {
    for(const [word,w] of hints.get(prefix.slice(-n))||[]) {
      if (text.startsWith(word)||word.startsWith(text))
        return Math.log1p(Number(w)/12)*(n===1 ? .75 : 1.5)*(text.length===word.length?1:.7);
    }
  }
  return 0;
}
function makeInitials(tsv) {
  const table=new Map();
  for (const row of tsv.trim().split(/\r?\n/)) {
    const [letter,characters]=row.split('\t');
    for (const ch of characters) table.set(ch,letter);
  }
  return table;
}
function suggest(table,text,phrases) {
  let code='';
  for (const ch of text) {
    code+=/^[a-zA-Z]$/.test(ch)?ch.toLowerCase():table.get(ch)||'';
    if(code.length>=24)break;
  }
  if(code.length<2)return '';
  if(/^[uv]/.test(code))code='x'+code;
  const used=new Set();
  for(const [key,value] of phrases) if(value!==text)used.add(digits(key));
  for(let n=Math.min(6,code.length);n<=Math.min(code.length,24);n++) {
    if(!used.has(digits(code.slice(0,n))))return code.slice(0,n);
  }
  return code.slice(0,6);
}
function validate(key,text,phrases) {
  if(!text.trim() || text.length>100 || /[\p{Cc}\p{Zl}\p{Zp}]/u.test(text))return '请输入 1–100 个字符的单行短语。';
  if(/^[=+\-@]/.test(text.trim()))return '为避免被表格软件当作公式，请更换开头的符号。';
  if(!/^[a-z]{2,24}$/.test(key)||key.includes('\n'))return '请用 2–24 个英文字母填写简码。';
  if(/^[uv]/.test(key))return '全拼的 U 和 V 会打开工具，请换个开头。';
  if(phrases.has(key))return '此简码已使用，请换一个或先移除旧条目。';
  if(phrases.size>=500)return '最多 500 条。请先导出备份。';
  return '';
}
if (typeof module!=='undefined') module.exports={makeDictionary,matches,route,digits,makeHints,transition,makeInitials,suggest,validate};
