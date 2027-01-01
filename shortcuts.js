'use strict';
// No URL, network, clipboard or persistent storage access.
(()=>{
  const initials=makeInitials(YUYAN.initials);
  const phrases=new Map();
  const field=$('#phrase'), key=$('#shortcut'), note=$('#digits'), download=$('#export');
  const content=()=>field.value.trim();
  const current=()=>key.value.trim().replace(/[A-Z]/g,ch=>ch.toLowerCase());
  let manual=false;
  function update() {
    const proposal=suggest(initials,content(),phrases);
    if(!manual) key.value=proposal;
    const code=current();
    const error=validate(code,content(),phrases);
    const nine=digits(code);
    const clash=Array.from(phrases.keys()).find(k=>digits(k)===nine && k!==code);
    note.textContent=error||(clash?'与 '+clash+' 同为九键 '+nine+'，可改简码或保留两条。':'九键 '+nine+' · 简码可以手动修改');
  }
  function refresh() {
    const rows=[];
    for(const [code,text] of phrases) {
      const row=document.createElement('div');
      const label=document.createElement('b'), value=document.createElement('span');
      label.textContent=code;value.textContent=text;
      const remove=button('移除',()=>{phrases.delete(code);refresh();field.focus();});
      remove.setAttribute('aria-label','移除 '+code);
      row.append(label,value,remove);rows.push(row);
    }
    $('#saved').replaceChildren(...rows);
    download.disabled=!phrases.size;
    download.textContent=phrases.size?'下载 TSV · '+phrases.size+' 条':'下载 TSV';
    update();
  }
  field.oninput=()=>{if(!field.value)manual=false;update();};
  key.oninput=()=>{manual=true;update();};
  $('#suggest').onclick=()=>{manual=false;update();key.focus();key.select();};
  function add(){
    const code=current(), text=content();
    const error=validate(code,text,phrases);
    if(error){note.textContent=error;return;}
    phrases.set(code,text);field.value='';manual=false;
    refresh();field.focus();
    const list=$('#saved');list.scrollTop=list.scrollHeight;
    note.textContent='已添加 '+code+' · 九键 '+digits(code);
  }
  $('#add').onclick=add;
  for(const input of [key,field])input.addEventListener('keydown',e=>{
    if(e.key==='Enter' && !e.isComposing && e.keyCode!==229){e.preventDefault();add();}
  });
  download.onclick=()=>{
    if(!phrases.size)return;
    const data=Array.from(phrases,([k,v])=>k+'\t'+v+'\n').join('');
    const url=URL.createObjectURL(new Blob([data],{type:'text/tab-separated-values;charset=utf-8'}));
    const link=document.createElement('a');link.href=url;link.download='yuyan-phrases.tsv';
    document.body.append(link);link.click();link.remove();
    setTimeout(()=>URL.revokeObjectURL(url),30000);
  };
  refresh();
  addEventListener('pageshow',event=>{
    if(!event.persisted){field.value='';key.value='';manual=false;refresh();}
  });
})();
