"use strict";
const $=id=>document.getElementById(id);
const pageNames={home:"首页",playlists:"歌单",mine:"我的",settings:"设置",player:"播放器",search:"搜索",collection:"歌单详情",detail:"其他详情",stats:"听歌统计",backup:"备份",storage:"存储",about:"关于",privacy:"隐私",network:"网络",license:"许可",disclaimer:"声明"};
const page=x=>pageNames[x]||x||"未知";
const region=x=>{if(!x||x==="ZZ")return "未知";try{return new Intl.DisplayNames(["zh-CN"],{type:"region"}).of(x)||x;}catch{return x;}};
const format=n=>Number(n||0).toLocaleString("zh-CN");
const model=(code,name)=>name?`${code}（${name}）`:code||"未知";
const fmt=new Intl.DateTimeFormat("zh-CN",{timeZone:"Asia/Shanghai",year:"numeric",month:"2-digit",day:"2-digit",hour:"2-digit",minute:"2-digit",second:"2-digit",hourCycle:"h23"});
const beijing=t=>t?fmt.format(new Date(t.replace(" ","T").replace(/\.(\d{3})\d+/,".$1")+"Z")):"—";
const compact=t=>beijing(t).replace(/\D/g,"").slice(0,12);
const interval=r=>`${compact(r.started_at)}–${compact(r.ended_at)} (${Math.floor(Number(r.elapsed)/60)}min ${Number(r.elapsed)%60}s)`;
const dayNow=()=>new Intl.DateTimeFormat("sv-SE",{timeZone:"Asia/Shanghai",year:"numeric",month:"2-digit",day:"2-digit"}).format(new Date());
let csrf="",latest=null,userOffset=0,historyOffset=0,selected=null,busy=false,logged=false;
const message=t=>{$("message").textContent=t;};
async function api(action,params={},payload=null){
 const url=new URL("api.php",location.href);url.searchParams.set("action",action);
 for(const [k,v] of Object.entries(params))url.searchParams.set(k,v);
 const res=await fetch(url,{credentials:"same-origin",cache:"no-store",...(payload?{method:"POST",headers:{"Content-Type":"application/json"},body:JSON.stringify(payload)}:{})});
 const d=await res.json();if(!res.ok)throw Object.assign(new Error(d.error||"请求失败"),{status:res.status});return d;
}
function setLogin(ok){logged=ok;$("login").hidden=ok;$("dashboard").hidden=!ok;$("logout").hidden=!ok;}
function node(tag,text){const e=document.createElement(tag);e.textContent=String(text??"");return e;}
function table(id,heads,rows){
 const target=$(id),t=document.createElement("table"),thead=document.createElement("thead"),tr=document.createElement("tr");
 heads.forEach(h=>tr.append(node("th",h)));thead.append(tr);t.append(thead);const body=document.createElement("tbody");
 for(const row of rows){const r=document.createElement("tr");for(const v of row){const td=document.createElement("td");if(v instanceof Node)td.append(v);else td.textContent=String(v??"—");r.append(td);}body.append(r);}
 if(!rows.length){const r=document.createElement("tr"),td=node("td","暂无数据");td.colSpan=heads.length;r.append(td);body.append(r);}
 t.append(body);target.replaceChildren(t);
}
function metrics(data){
 const list=[["页面访问 PV",data.current.pv,data.previous.pv],["独立安装 UV",data.current.uv,data.previous.uv],["访问会话",data.current.sessions,data.previous.sessions],["累计访问分钟",Math.round(data.current.seconds/60),Math.round(data.previous.seconds/60)],["实时在线 UV",data.active.uv,null],["实时访问会话",data.active.sessions,null]];
 $("metrics").replaceChildren(...list.map(([title,n,prev])=>{const card=node("div","");card.className="card metric";card.append(node("small",title),node("strong",format(n)),node("p",prev===null?"最近 90 秒":"前期 "+format(prev)+(Number(prev)>0?` · ${((Number(n)-Number(prev))/Number(prev)*100).toFixed(1)}%`:"")));return card;}));
}
const days=(start,end)=>{const result=[];for(let d=new Date(start+"T00:00:00Z");d<=new Date(end+"T00:00:00Z")&&result.length<366;d.setUTCDate(d.getUTCDate()+1))result.push(d.toISOString().slice(0,10));return result;};
function trends(){
 if(!latest)return;const dates=days($("start").value,$("end").value),prevStart=new Date(dates[0]+"T00:00:00Z");prevStart.setUTCDate(prevStart.getUTCDate()-dates.length);
 const prevDates=dates.map((_,i)=>{const x=new Date(prevStart);x.setUTCDate(x.getUTCDate()+i);return x.toISOString().slice(0,10);});
 const lookup=Object.fromEntries(latest.trend.map(r=>[r.day,r])),old=Object.fromEntries(latest.previous_trend.map(r=>[r.day,r])),key=$("metric").value;
 const a=dates.map(d=>Number(lookup[d]?.[key]||0)),b=prevDates.map(d=>Number(old[d]?.[key]||0));
 const canvas=$("trend"),ctx=canvas.getContext("2d"),W=canvas.width,H=canvas.height,pad=48,max=Math.max(1,...a,...b),style=getComputedStyle(document.documentElement);
 ctx.clearRect(0,0,W,H);ctx.font="12px system-ui";ctx.fillStyle=style.getPropertyValue("--muted");ctx.strokeStyle=style.getPropertyValue("--line");
 for(let j=0;j<=4;j++){let y=H-pad-(H-2*pad)*j/4;ctx.beginPath();ctx.moveTo(pad,y);ctx.lineTo(W-pad,y);ctx.stroke();ctx.fillText(format(Math.round(max*j/4)),3,y+4);}
 const plot=(series,color)=>{ctx.strokeStyle=color;ctx.fillStyle=color;ctx.lineWidth=2.5;ctx.beginPath();series.forEach((n,i)=>{const x=pad+(W-2*pad)*(series.length===1?.5:i/(series.length-1)),y=H-pad-(H-2*pad)*n/max;i?ctx.lineTo(x,y):ctx.moveTo(x,y);});ctx.stroke();if(series.length===1){ctx.beginPath();ctx.arc(W/2,H-pad-(H-2*pad)*series[0]/max,4,0,Math.PI*2);ctx.fill();}};
 plot(b,style.getPropertyValue("--compare"));plot(a,style.getPropertyValue("--accent"));ctx.fillStyle=style.getPropertyValue("--muted");ctx.fillText(dates[0]||"",pad,H-12);ctx.textAlign="right";ctx.fillText(dates.at(-1)||"",W-pad,H-12);ctx.textAlign="left";
 table("trendTable",["本期日期","PV","UV","会话","分钟","前期日期","前期 PV","前期 UV","前期会话","前期分钟"],dates.map((d,i)=>[d,format(lookup[d]?.pv),format(lookup[d]?.uv),format(lookup[d]?.sessions),format(Math.round((lookup[d]?.seconds||0)/60)),prevDates[i],format(old[prevDates[i]]?.pv),format(old[prevDates[i]]?.uv),format(old[prevDates[i]]?.sessions),format(Math.round((old[prevDates[i]]?.seconds||0)/60))]));
}
function breakdown(id,rows,fn){table(id,["分类","PV","UV","会话","分钟"],rows.map(r=>[fn(r.label),format(r.pv),format(r.uv),format(r.sessions),format(Math.round(r.seconds/60))]));}
async function refresh(){
 if(!logged||busy)return;const start=$("start").value,end=$("end").value;if(!start||!end||start>end){message("请选择有效日期范围");return;}busy=true;
 try{const [data,live]=await Promise.all([api("overview",{start,end}),api("live")]);latest=data;metrics(data);trends();
 breakdown("pages",data.breakdown.page,page);breakdown("countries",data.breakdown.country,region);breakdown("systems",data.breakdown.os,x=>"Android "+x);
 $("activity").replaceChildren(...[["日活","day"],["周活","week"],["月活","month"],["年活","year"]].map(([s,k])=>node("p",s+"："+format(data.activity[k]))));
 table("activePages",["页面","实时 UV","访问区间"],data.active_pages.map(r=>[page(r.page),format(r.uv),format(r.pv)]));
 table("live",["安装标识（前缀）","会话","页面","时段","设备","系统"],live.rows.map(r=>[r.installation_id.slice(0,12),r.session_id.slice(0,8),page(r.page),interval(r),r.model,r.os]));
 message("最后刷新："+fmt.format(new Date()));}catch(e){handle(e);}finally{busy=false;}
}
async function users(){try{const data=await api("users",{offset:userOffset});table("users",["标识（前缀）","品牌","设备型号","CPU/SoC","Android","国家/地区","首次访问","最近访问","详情"],data.rows.map(r=>{const b=node("button","查看");b.addEventListener("click",()=>{selected=r.id;historyOffset=0;history();});return [r.id.slice(0,12),r.brand,model(r.model,r.model_market),model(r.soc,r.soc_market),r.os,region(r.country),beijing(r.first_seen),beijing(r.last_seen),b];}));$("usersPrev").disabled=userOffset===0;$("usersNext").disabled=data.rows.length<50;}catch(e){handle(e);}}
async function history(){if(!selected)return;try{const {user:u,rows}=await api("history",{id:selected,offset:historyOffset});$("detail").hidden=false;$("userInfo").replaceChildren(...[["安装标识",u.id],["设备",u.brand+" "+model(u.model,u.model_market)],["CPU/SoC",u.soc_vendor+" "+model(u.soc,u.soc_market)],["Android",u.os+" (API "+u.sdk+")"],["应用版本",u.app],["国家/地区",region(u.country)],["首次访问",beijing(u.first_seen)],["最近访问",beijing(u.last_seen)]].map(([k,v])=>node("p",k+"："+v)));table("history",["页面","会话","访问区间（北京时间）","地区","状态"],rows.map(r=>[page(r.page),r.session_id.slice(0,8),interval(r),region(r.country),Number(r.closed)?"已结束":"未收到结束事件"]));$("historyPrev").disabled=historyOffset===0;$("historyNext").disabled=rows.length<50;}catch(e){handle(e);}}
function handle(e){message(e.message);if(e.status===401){setLogin(false);api("session").then(d=>{csrf=d.csrf;}).catch(()=>{});}}
$("start").value=$("end").value=dayNow();$("refresh").addEventListener("click",()=>{refresh();users();history();});$("metric").addEventListener("change",trends);
$("usersPrev").addEventListener("click",()=>{userOffset=Math.max(0,userOffset-50);users();});$("usersNext").addEventListener("click",()=>{userOffset+=50;users();});
$("historyPrev").addEventListener("click",()=>{historyOffset=Math.max(0,historyOffset-50);history();});$("historyNext").addEventListener("click",()=>{historyOffset+=50;history();});
$("loginForm").addEventListener("submit",async e=>{e.preventDefault();try{const d=await api("login",{},{user:$("username").value,password:$("password").value,csrf});csrf=d.csrf;$("password").value="";setLogin(true);refresh();users();}catch(e){handle(e);}});
$("logout").addEventListener("click",async()=>{try{await api("logout",{},{csrf});setLogin(false);const d=await api("session");csrf=d.csrf;$("detail").hidden=true;selected=null;message("已退出");}catch(e){handle(e);}});
setInterval(()=>{if(logged&&$("auto").checked&&!document.hidden)refresh();},15000);
api("session").then(d=>{csrf=d.csrf;setLogin(d.logged_in);if(d.logged_in){refresh();users();}}).catch(e=>{message(e.message);setLogin(false);});
