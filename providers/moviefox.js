const BASE = "https://repo-ten-dusky-76.vercel.app";

function getStreams(tmdbId, mediaType, seasonNum, episodeNum) {
  const isTv = mediaType === "tv" || mediaType === "series";
  const type = isTv ? "series" : "movie";
  const id = isTv
    ? `tmdb:series:${tmdbId}:${Number(seasonNum) || 1}:${Number(episodeNum) || 1}`
    : `tmdb:movie:${tmdbId}`;
  const url = `${BASE}/stream/${type}/${encodeURIComponent(id)}.json`;
  return fetch(url)
    .then(r => r.ok ? r.json() : { streams: [] })
    .then(body => (Array.isArray(body && body.streams) ? body.streams : []).map((s, i) => ({
      name: s.name || `MovieFox ${i + 1}`,
      title: s.title || "MovieFox",
      url: s.url,
      quality: s.quality || "Unknown",
      size: s.size || "Unknown",
      headers: (s.behaviorHints && s.behaviorHints.proxyHeaders && s.behaviorHints.proxyHeaders.request) || s.headers || {},
      provider: "moviefox"
    })).filter(s => typeof s.url === "string" && /^https?:/i.test(s.url)))
    .catch(() => []);
}

if (typeof module !== "undefined" && module.exports) module.exports = { getStreams };
else global.getStreams = getStreams;
