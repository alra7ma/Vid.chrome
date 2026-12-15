package com.example.data.remote.network

internal object LocalWifiHttpPages {

    fun buildPortalHtml(sessionToken: String = ""): String = """
<!DOCTYPE html>
<html lang="ar" dir="rtl">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1">
<title>بوابة فيديوهاتك اللاسلكية</title>
<style>
  body{font-family:system-ui,-apple-system,sans-serif;background:#0B0F17;color:#F1F5F9;margin:0;padding:20px}
  .wrap{max-width:960px;margin:auto}
  .card{background:#121826;border:1px solid #2D3952;border-radius:16px;padding:18px;margin-bottom:16px}
  h1,h2{margin-top:0;color:#F5A623}
  input,button{padding:10px 14px;border-radius:10px;border:1px solid #2D3952;font-size:14px}
  input{background:#1A2233;color:#fff;width:100%;box-sizing:border-box;margin-bottom:8px}
  button{background:#F5A623;color:#1B1200;font-weight:bold;cursor:pointer;border:none}
  .grid{display:grid;grid-template-columns:repeat(auto-fill,minmax(240px,1fr));gap:12px}
  .item{background:#1A2233;padding:12px;border-radius:12px}
  a{color:#22D3EE;text-decoration:none;font-weight:bold}
</style>
</head>
<body>
<div class="wrap">
  <h1>بوابة فيديوهاتك — المشاركة والتحكم اللاسلكي</h1>
  <div class="card">
    <h2>إرسال رابط إلى طابور التنزيل على الهاتف (Remote Queue)</h2>
    <input id="dlUrl" type="url" dir="ltr" placeholder="https://example.com/video.mp4">
    <input id="dlTitle" type="text" placeholder="اسم اختياري للملف">
    <button onclick="sendRemoteDownload()">إرسال لطابور الهاتف</button>
    <p id="dlStatus"></p>
  </div>
  <div class="card">
    <h2>رفع فيديو من الكمبيوتر إلى الهاتف</h2>
    <input id="upFile" type="file" accept="video/*">
    <button onclick="uploadVideo()">رفع للهاتف الآن</button>
    <p id="upStatus"></p>
  </div>
  <div class="card">
    <h2>فيديوهات الهاتف المتاحة للتنزيل والمشاهدة</h2>
    <div id="videos" class="grid">جاري التحميل...</div>
  </div>
  <div class="card">
    <h2>مسودات المشاريع</h2>
    <div id="projects" class="grid"></div>
  </div>
</div>
<script>
const PORTAL_TOKEN = "${sessionToken.replace(Regex("[^a-zA-Z0-9_-]"), "")}";
function esc(s){
  return String(s==null?'':s).replace(/[&<>"']/g,function(c){
    return ({'&':'&amp;','<':'&lt;','>':'&gt;','"':'&quot;',"'":'&#39;'})[c];
  });
}
async function loadData(){
  const headers={'X-Vidyohatek-Token':PORTAL_TOKEN};
  const vRes=await fetch('/api/videos',{headers}); const videos=await vRes.json();
  document.getElementById('videos').innerHTML=videos.map(function(v){
    return '<div class="item"><div><b>'+esc(v.title)+'</b></div><div dir="ltr">'+(Number(v.sizeBytes||0)/1048576).toFixed(1)+' MB • '+esc(v.format)+'</div><div style="margin-top:8px"><a href="'+esc(v.streamUrl)+'&download=1">تنزيل</a> • <a href="'+esc(v.streamUrl)+'" target="_blank" rel="noopener">تشغيل</a></div></div>';
  }).join('') || 'لا توجد فيديوهات مفهرسة';
  const pRes=await fetch('/api/projects',{headers}); const projects=await pRes.json();
  document.getElementById('projects').innerHTML=projects.map(function(p){
    return '<div class="item"><b>'+esc(p.title)+'</b><div dir="ltr">'+esc(p.aspectRatio)+' • '+esc(p.status)+'</div></div>';
  }).join('') || 'لا توجد مسودات';
}
async function sendRemoteDownload(){
  const url=document.getElementById('dlUrl').value.trim();
  const title=document.getElementById('dlTitle').value.trim();
  if(!url) return;
  const r=await fetch('/api/remote-download',{method:'POST',headers:{'Content-Type':'application/json','X-Vidyohatek-Token':PORTAL_TOKEN},body:JSON.stringify({url,title})});
  const j=await r.json();
  document.getElementById('dlStatus').textContent=j.message||'تم الإرسال';
  document.getElementById('dlUrl').value='';
}
async function uploadVideo(){
  const f=document.getElementById('upFile').files[0];
  if(!f) return;
  document.getElementById('upStatus').textContent='جاري الرفع...';
  const r=await fetch('/upload?filename='+encodeURIComponent(f.name),{method:'POST',headers:{'X-Filename':f.name,'X-Vidyohatek-Token':PORTAL_TOKEN},body:f});
  const j=await r.json();
  document.getElementById('upStatus').textContent=j.ok?'تم الرفع والحفظ بنجاح!':'فشل الرفع';
  loadData();
}
loadData();
</script>
</body>
</html>
    """.trimIndent()
}
