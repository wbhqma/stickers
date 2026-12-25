const $=id=>document.getElementById(id)
const el=(tag,value)=>{const node=document.createElement(tag);node.textContent=value;return node}
const filters=new Set(), colors=['#fff1b6','#e1dcff','#d4f2e5','#ffdfd8','#d8eaff','#ffdedf','#f9ebc7','#e3efcb']
let page=1,last=1,current,seq=0,timer,url
let sort='discover',expanded=false
let availableTags=[]
const compact=matchMedia('(max-width: 780px)')
const narrow=matchMedia('(max-width: 475px)')
const tiny=matchMedia('(max-width: 375px)')
for(const size of [compact,narrow,tiny]){
  size.addEventListener('change',()=>renderFilters(availableTags))
}
const topics=new Map([['开心','happy'],['生气','angry'],['摸鱼','fish'],['可爱','heart'],['猫猫','cat'],['委屈','sad'],['晚安','night']])
const src=x=>'/api/images/'+x.id
const token=x=>localStorage.getItem('owner:'+x.id)
function notice(value){
  $('toast').textContent=value;$('toast').hidden=false
  clearTimeout(timer);timer=setTimeout(()=>$('toast').hidden=true,3200)
}
async function api(path,options){
  const r=await fetch('/api/'+path,options)
  const data=await r.json().catch(()=>({}))
  if(!r.ok)throw Error(data.error||'请求失败，请稍后重试')
  return data
}
function params(random=false){
  return new URLSearchParams({page,q:$('query').value,tags:[...filters].join(','),random,sort})
}
function renderFilters(tags){
  availableTags=tags
  const bar=$('filters')
  const labels=[...new Set([...topics.keys()].filter(t=>tags.includes(t)).concat(tags,[...filters]))]
  const limit=tiny.matches?0:narrow.matches?1:compact.matches?2:7
  bar.replaceChildren()
  for(const [i,label] of ['',...labels].entries()){
    const selected=label?filters.has(label):!filters.size
    if(i>limit&&!selected&&!expanded)continue
    const b=el('button',label||'全部')
    const icon=label?topics.get(label)||'tag':'all'
    b.insertAdjacentHTML('afterbegin','<svg aria-hidden="true" viewBox="0 0 32 32"><use href="/topics.svg#'+icon+'"/></svg>')
    b.setAttribute('aria-pressed',selected)
    b.onclick=()=>{
      if(!label)filters.clear()
      else if(selected)filters.delete(label)
      else if(filters.size===8)return notice('最多同时筛选 8 个标签')
      else filters.add(label)
      load()
    }
    bar.append(b)
  }
  if(labels.length>limit){
    const more=el('button',expanded?'收起':'更多')
    more.className='more'
    more.setAttribute('aria-expanded',expanded)
    more.onclick=()=>{expanded=!expanded;renderFilters(tags)}
    bar.append(more)
  }
}
for(const tab of $('sort').children){
  tab.onclick=()=>{
    sort=tab.dataset.sort
    for(const b of $('sort').children)b.setAttribute('aria-pressed',b===tab)
    load()
  }
}
function openItem(x){
  current=x
  $('large').src=src(x);$('large').alt=x.name
  $('title').textContent=x.name
  $('by').textContent='作者 · '+(x.author||'匿名')
  $('intro').textContent=x.bio
  $('labels').textContent=x.tags?'#'+x.tags.split(',').join('   #'):''
  $('download').href=src(x)+'?download=true'
  $('manage').hidden=!token(x)
  $('viewer').showModal()
}
function card(x,i){
  const tile=el('article','');tile.className='tile';tile.tabIndex=0
  tile.onclick=()=>openItem(x)
  tile.onkeydown=e=>{if(e.target===tile&&['Enter',' '].includes(e.key)){e.preventDefault();openItem(x)}}
  const art=el('div','');art.className='art';art.style.setProperty('--bg',colors[i%8])
  const img=new Image();img.alt=x.name;img.loading='lazy';img.src=src(x)
  art.append(img)
  if(x.format==='gif')art.append(el('small','GIF'))
  const meta=el('div','');meta.className='meta'
  const info=el('div','');info.append(el('b',x.name),el('small',x.author||'匿名'))
  const save=el('a','');save.className='save';save.title='下载 '+x.name
  save.href=src(x)+'?download=true';save.download='';save.onclick=e=>e.stopPropagation()
  save.innerHTML='<svg viewBox="0 0 24 24"><path d="M12 3v12m-5-5 5 5 5-5M4 16v4h16v-4"/></svg>'
  meta.append(info,save);tile.append(art,meta);return tile
}
async function load(n=1){
  page=n;const ticket=++seq
  $('status').textContent='正在加载…'
  try{
    const data=await api('stickers?'+params())
    if(ticket!==seq)return
    last=Math.max(1,Math.ceil(data.total/24))
    if(n>last)return load(last)
    $('count').textContent='共 '+data.total+' 张　·　'
    $('grid').replaceChildren(...data.items.map(card))
    renderFilters(data.tags)
    $('random').disabled=!data.total
    $('status').textContent=data.total?'':filters.size||$('query').value?'没有匹配的表情，换个词试试':'还没有作品，上传第一张表情包吧！'
    $('pager').hidden=last===1;$('prev').disabled=n===1;$('next').disabled=n===last
    $('page').textContent=n+' / '+last
  }catch(e){$('status').textContent=e.message}
}
$('prev').onclick=()=>{load(page-1);scrollTo(0,0)}
$('next').onclick=()=>{load(page+1);scrollTo(0,0)}
$('random').onclick=async()=>{
  try{const data=await api('stickers?'+params(true));if(data.items.length)openItem(data.items[0]);else notice('没有匹配的表情')}
  catch(e){notice(e.message)}
}
let debounce
$('query').oninput=()=>{clearTimeout(debounce);debounce=setTimeout(()=>load(),240)}
document.querySelectorAll('.close').forEach(b=>b.onclick=()=>b.closest('dialog').close())
$('upload').onclick=()=>$('editor').showModal()
const form=$('post'), file=form.elements.file
file.onchange=()=>{
  URL.revokeObjectURL(url)
  const f=file.files[0]
  $('preview').hidden=!f
  if(f)$('preview').src=url=URL.createObjectURL(f)
  $('message').textContent=f?.size>10485760?'文件超过 10 MB':''
}
form.onsubmit=async e=>{
  e.preventDefault()
  if(!form.elements.name.value.trim())return $('message').textContent='名字不能为空'
  if(file.files[0].size>10485760)return $('message').textContent='文件超过 10 MB'
  const data=new FormData(form)
  $('submit').disabled=true;$('submit').textContent='AI 正在审核…';$('message').textContent=''
  try{
    const result=await api('stickers',{method:'POST',body:data})
    try{localStorage.setItem('owner:'+result.id,result.token)}catch{}
    $('editor').close();form.reset();file.onchange();filters.clear();$('query').value=''
    await load();notice('审核通过，表情包已发布')
  }catch(err){$('message').textContent=err.message}
  finally{$('submit').disabled=false;$('submit').textContent='提交 AI 审核'}
}
async function manage(remove){
  const item=current
  const tags=remove?null:prompt('用空格或逗号分隔标签，清空可移除全部',item.tags)
  if(remove?!confirm('永久删除这张表情包？'):tags===null)return
  $('edit').disabled=$('delete').disabled=true
  if(!remove)$('edit').textContent='正在审核…'
  try{
    await api('stickers/'+item.id+(remove?'':'/tags?'+new URLSearchParams({tags})),
      {method:remove?'DELETE':'PUT',headers:{'X-Owner':token(item)}})
    if(remove)localStorage.removeItem('owner:'+item.id)
    $('viewer').close();filters.clear();load(page);notice(remove?'已删除':'标签已更新')
  }catch(e){alert(e.message)}
  finally{
    $('edit').disabled=$('delete').disabled=false
    $('edit').textContent='编辑标签'
  }
}
$('edit').onclick=()=>manage(false)
$('delete').onclick=()=>manage(true)
load()
