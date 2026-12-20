var BASE = "https://nuvio-hungrysturdy.onrender.com/hungrysturdy";
function getStreams(tmdbId, mediaType, seasonNum, episodeNum) {
  var type = mediaType === "tv" || mediaType === "series" ? "series" : "movie";
  var id = String(tmdbId || "").trim();
  if (!id) return Promise.resolve([]);
  var url = BASE + "/aggregate/" + type + "/" + encodeURIComponent(id) + ".json?season=" +
    encodeURIComponent(String(seasonNum || 1)) + "&episode=" + encodeURIComponent(String(episodeNum || 1));
  return fetch(url, { headers: { Accept: "application/json" } }).then(function(r) {
    return r.ok ? r.json() : { streams: [] };
  }).then(function(body) { return body && Array.isArray(body.streams) ? body.streams : []; })
    .catch(function() { return []; });
}
if (typeof module !== "undefined" && module.exports) module.exports = { getStreams: getStreams };
else if (typeof global !== "undefined") global.getStreams = getStreams;
