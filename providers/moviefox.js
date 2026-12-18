/* MovieFox Nuvio bridge. The hosted Vercel add-on owns all server extraction. */
const HOSTS=["https://repo-ten-dusky-76.vercel.app","https://nuvio-hungrysturdy.vercel.app"];
function getStreams(tmdbId,mediaType,seasonNum,episodeNum){
  const tv=mediaType==="tv"||mediaType==="series";
  const type=tv?"series":"movie";
  let id=String(tmdbId||"");
  if(!id)return Promise.resolve([]);
  if(!/^tmdb:|^tt\d+$/.test(id))id="tmdb:"+(tv?"series":"movie")+":"+id;
  if(tv)id+=(":"+(Number(seasonNum)||1)+":"+(Number(episodeNum)||1));
  const calls=HOSTS.map(host=>fetch(host+"/stream/"+type+"/"+encodeURIComponent(id)+".json",{headers:{Accept:"application/json"}}).then(r=>r.ok?r.json():{streams:[]}).then(body=>(Array.isArray(body.streams)?body.streams:[]).map((s,i)=>({name:s.name||("MovieFox • "+(s.provider||"Server")+" • "+(s.server||("Stream "+(i+1)))),title:s.title||"MovieFox",url:s.url,quality:s.quality||"Unknown",size:s.size||"Unknown",headers:(s.behaviorHints&&s.behaviorHints.proxyHeaders&&s.behaviorHints.proxyHeaders.request)||s.headers||{},provider:"moviefox"})).filter(s=>/^https?:\/\//i.test(String(s.url||""))).catch(()=>[]));
  return Promise.all(calls).then(batches=>{const seen={};return batches.flat().filter(s=>{if(seen[s.url])return false;seen[s.url]=true;return true;});});
}
if(typeof module!=="undefined"&&module.exports)module.exports={getStreams};
if(typeof globalThis!=="undefined")globalThis.getStreams=getStreams;
