var HOSTS=["https://repo-ten-dusky-76.vercel.app","https://nuvio-hungrysturdy.vercel.app"];
function getStreams(tmdbId,mediaType,seasonNum,episodeNum){
  var tv=mediaType==="tv"||mediaType==="series";
  var type=tv?"series":"movie";
  var raw=String(tmdbId||"");
  if(!raw)return Promise.resolve([]);
  var id=/^(tmdb:|tt[0-9]+$)/.test(raw)?raw:"tmdb:"+(tv?"series":"movie")+":"+raw;
  if(tv)id=id+":"+(Number(seasonNum)||1)+":"+(Number(episodeNum)||1);
  function call(host){return fetch(host+"/stream/"+type+"/"+encodeURIComponent(id)+".json",{headers:{Accept:"application/json"}}).then(function(r){return r.ok?r.json():{streams:[]};}).then(function(body){var list=body&&Array.isArray(body.streams)?body.streams:[];return list.map(function(s,i){return {name:s.name||("MovieFox Stream "+(i+1)),title:s.title||"MovieFox",url:s.url,quality:s.quality||"Unknown",size:s.size||"Unknown",headers:s.headers||{},provider:"moviefox"};}).filter(function(s){return /^https?:\/\//i.test(String(s.url||""));});}).catch(function(){return [];});}
  return Promise.all(HOSTS.map(call)).then(function(batches){var out=[],seen={};batches.forEach(function(list){list.forEach(function(s){if(!seen[s.url]){seen[s.url]=true;out.push(s);}});});return out;});
}
if(typeof module!=="undefined"&&module.exports){module.exports={getStreams:getStreams};}else if(typeof global!=="undefined"){global.getStreams=getStreams;}
