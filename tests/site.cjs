// Run from the project root with node --test tests/site.cjs.
const {test}=require('node:test');
const assert=require('node:assert/strict');
const fs=require('node:fs');
const {makeDictionary,matches,route,digits,makeHints,transition,makeInitials,suggest,validate}=require('../web/engine');
const tsv=file=>fs.readFileSync('data/'+file+'.tsv','utf8');
const phrases=makeDictionary(tsv('chat'));

test('the public example is available on both keyboards',()=>{
  assert.equal(phrases.length,1428);
  const sample=phrases[240];
  assert.equal(sample.text,'路上注意安全');
  assert.equal(sample.full.length,18);
  for(const [layout,code] of [[26,'lszyaq'],[9,'579927']]){
    assert.equal(route(phrases,sample,layout),code);
    assert.equal(matches(phrases,code,layout)[0],sample);
    assert.equal(matches(phrases,code.slice(0,2),layout).length,0);
  }
});
test('every displayed shortcut reaches its target in the two suggestions',()=>{
  for(const layout of [26,9]){
    let reachable=0;
    for(const row of phrases){
      const code=route(phrases,row,layout);
      if(!code)continue;
      const list=matches(phrases,code,layout);
      assert.ok(list.length<=2 && list.some(r=>r.text===row.text));
      reachable++;
    }
    console.log(layout,reachable,'reachable of',phrases.length);
    assert.ok(reachable>=(layout===9?1424:1427));
  }
});
test('local prefix ranking changes both ways',()=>{
  const hints=makeHints(tsv('qwen-context'));
  for(const [a,b,x,y] of [['回复','恢复','请及时','运动后体力'],['联系','练习','有空主动','坚持书法'],['时间','事件','快到下班','发生了重大']]){
    assert.ok(transition(hints,x,a)>transition(hints,x,b));
    assert.ok(transition(hints,y,a)<transition(hints,y,b));
    assert.equal(transition(hints,'',a),0);
  }
});
test('private codes match Windows, flag collisions and reject malformed TSV',()=>{
  const table=makeInitials(tsv('initials'));
  const entries=new Map();
  const get=s=>suggest(table,s,entries);
  assert.equal(get('路上注意安全！'),'lszyaq');
  assert.equal(digits(get('路上注意安全！')),'579927');
  assert.equal(get('VIP'),'xvip');
  assert.equal(get('!?1'),'');
  entries.set('kpwxap','别的短语');
  assert.equal(get('路上注意安全呀'),'lszyaqy');
  for(const [k,v] of [['kpwxap','覆盖'],['ua','拆字'],['ab','a\tb'],['a\n','xx'],['ab','=1'],['ab','🍏'.repeat(51)],['ab','x\u2028y']])
    assert.ok(validate(k,v,entries));
  assert.equal(validate('ok','收到，马上办！',entries),'');
});
