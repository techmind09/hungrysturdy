function getStreams(tmdbId, mediaType, season, episode) {
    var PROVIDER = "OttBangla";
    var BASE_URL = "https://ottbangla.top";
    var API_BASE = BASE_URL + "/rest-api/v130/";
    var TMDB_API = "https://api.themoviedb.org/3";
    var TMDB_KEY = (typeof TMDB_API_KEY !== "undefined" && TMDB_API_KEY) || "";
    var USER_AGENT = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/157.0.0.0 Safari/537.36";
    var IS_TV = typeof setTimeout === "undefined" && typeof TextEncoder === "undefined" && typeof crypto === "undefined";
    var HEADERS = {
        "API-KEY": "ott5$%$ff-*)( piry .",
        "User-Agent": "okhttp/4.9.0",
        "Accept": "application/json"
    };
    var PLAYER_UA = "exoplayer";

    mediaType = String(mediaType || "").toLowerCase().trim();
    if (mediaType === "series" || mediaType === "show" || mediaType === "other") mediaType = "tv";

    function runAll(list, fn) {
        if (!IS_TV) {
            return Promise.all(list.map(function (item) {
                return Promise.resolve().then(function () { return fn(item); }).then(null, function () { return null; });
            }));
        }
        var results = [];
        return list.reduce(function (chain, item) {
            return chain
                .then(function () { return fn(item); })
                .then(function (r) { results.push(r); }, function () { results.push(null); });
        }, Promise.resolve()).then(function () { return results; });
    }

    function buildQuery() {
        var isTv = mediaType === "tv";
        if (!/^\d+$/.test(String(tmdbId))) return null;
        if (!isTv && mediaType !== "movie") return null;
        if (isTv && (season == null || episode == null)) return null;
        return {
            type: mediaType,
            id: String(tmdbId),
            season: isTv ? parseInt(season, 10) : null,
            episode: isTv ? parseInt(episode, 10) : null
        };
    }

    function fetchJson(url, headers) {
        return Promise.resolve().then(function () {
            return fetch(url, { headers: headers || HEADERS });
        }).then(function (res) {
            return res.ok ? res.json() : null;
        }).then(null, function () {
            return null;
        });
    }

    function normalizeTitle(value) {
        return String(value || "").toLowerCase().replace(/[^a-z0-9]+/g, " ").trim();
    }

    function scoreTitleMatch(candidate, expected) {
        return candidate !== "" && candidate === expected ? 2 : 0;
    }

    function isYearMatch(year, expected) {
        if (!year || !expected) return true;
        return Math.abs(year - expected) <= 1;
    }

    function numberIn(label) {
        var m = /(\d+)/.exec(String(label || ""));
        return m ? parseInt(m[1], 10) : null;
    }

    function cleanTitle(title) {
        var s = String(title).replace(/\([^)]*\)|\[[^\]]*\]/g, " ")
            .replace(/\s*\b(Dual\s+Audio|Hindi\s+Dubbed(?:\s+Movie)?|Bangla\s+Dubbed(?:\s+Movie)?|Dubbed|Full\s+Movie)\b.*$/i, " ")
            .replace(/\s+/g, " ")
            .trim();
        var found = null;
        var m = /\s*[-\u2013]?\s*(?:S(\d{1,2})|Season\s*(\d+))\s*$/i.exec(s);
        if (m) {
            found = parseInt(m[1] || m[2], 10);
            s = s.slice(0, m.index);
        }
        s = s.replace(/\s+/g, " ").trim();
        return { name: s || String(title), season: found };
    }

    function fetchTmdbInfo(id, type) {
        return fetchJson(TMDB_API + "/" + type + "/" + id + "?api_key=" + TMDB_KEY, {
            "User-Agent": USER_AGENT,
            "Accept": "application/json"
        }).then(function (data) {
            if (!data || typeof data !== "object") return null;
            var titles = [];
            [data.title, data.name, data.original_title, data.original_name].forEach(function (t) {
                var n = normalizeTitle(t);
                if (typeof t === "string" && n && titles.indexOf(n) === -1) titles.push(n);
            });
            if (!titles.length) return null;
            var date = data.release_date || data.first_air_date;
            var year = parseInt(String(date || "").slice(0, 4), 10);
            return {
                titles: titles,
                year: year || null,
                queries: [data.title || data.name, data.original_title || data.original_name]
            };
        });
    }

    function toCandidates(data, isTv) {
        var out = [];
        if (!data || typeof data !== "object") return out;
        ["movie", "tvseries"].forEach(function (key) {
            var list = Array.isArray(data[key]) ? data[key] : [];
            list.forEach(function (item) {
                if (!item || typeof item !== "object" || item.videos_id == null) return;
                var title = typeof item.title === "string" ? item.title.trim() : "";
                if (!title) return;
                var flag = item.is_tvseries == null ? null : String(item.is_tvseries);
                var series = flag === "1" ? true : flag === "0" ? false : key === "tvseries";
                if (series !== isTv) return;
                var cleaned = cleanTitle(title);
                out.push({
                    id: String(item.videos_id),
                    name: normalizeTitle(cleaned.name),
                    season: cleaned.season,
                    year: parseInt(String(item.release || "").slice(0, 4), 10) || null
                });
            });
        });
        return out;
    }

    function qualityOf(url) {
        var m = /(2160|1440|1080|720|480|360)/.exec(url);
        if (!m) return "Auto";
        return m[1] + "p";
    }

    function buildRows(file, label, fileType, subs) {
        if (typeof file !== "string" || file.indexOf("http") !== 0) return [];
        var lower = file.toLowerCase();
        var ft = String(fileType || "").toLowerCase();
        var isHls = lower.indexOf(".m3u8") !== -1 || ft === "hls";
        var isDash = !isHls && (lower.indexOf(".mpd") !== -1 || ft === "dash");
        var subtitles = [];
        (Array.isArray(subs) ? subs : []).forEach(function (sub) {
            if (!sub || typeof sub.url !== "string" || sub.url.indexOf("http") !== 0) return;
            subtitles.push({ url: sub.url, language: sub.language || sub.srclang || sub.kind || "Subtitle" });
        });
        var quality = qualityOf(file);
        if (quality === "480p" || quality === "360p") return [];
        return [{
            label: typeof label === "string" ? label : "",
            url: file,
            quality: quality,
            isHls: isHls,
            isDash: isDash,
            subtitles: subtitles
        }];
    }

    function buildSortTag(rank) {
        var bits = Math.max(0, 11099 - rank).toString(2);
        while (bits.length < 20) bits = "0" + bits;
        return bits.split("").map(function (bit) {
            return bit === "1" ? "\uFEFF" : "\u200B";
        }).join("");
    }

    function formatServer(label) {
        var m = /^SERVER\s*#\s*(.+)$/i.exec(label);
        if (!m) return label;
        var rest = m[1].trim();
        if (/^\d+$/.test(rest)) {
            var n = parseInt(rest, 10);
            if (n < 1 || n > 3999) return "Server " + n;
            var pairs = [[1000, "M"], [900, "CM"], [500, "D"], [400, "CD"], [100, "C"], [90, "XC"], [50, "L"], [40, "XL"], [10, "X"], [9, "IX"], [5, "V"], [4, "IV"], [1, "I"]];
            var roman = "";
            pairs.forEach(function (pair) {
                while (n >= pair[0]) {
                    roman += pair[1];
                    n -= pair[0];
                }
            });
            return "Server " + roman;
        }
        return rest.charAt(0).toUpperCase() + rest.slice(1).toLowerCase();
    }

    function toStream(row) {
        var label = PROVIDER;
        var extra = formatServer(row.label.trim());
        if (extra && extra !== PROVIDER) label += " \u2022 " + extra;
        var tag = IS_TV && mediaType === "tv" ? "" : buildSortTag(row.rank);
        var stream = {
            name: tag + label,
            title: tag + label,
            url: row.url,
            quality: row.quality,
            headers: { "User-Agent": PLAYER_UA }
        };
        if (row.isHls) stream.type = "hls";
        else if (row.isDash) stream.type = "dash";
        if (row.subtitles.length) stream.subtitles = row.subtitles;
        return stream;
    }

    try {
        var query = buildQuery();
        if (!query) return Promise.resolve([]);
        var isTv = query.type === "tv";

        return fetchTmdbInfo(query.id, query.type).then(function (info) {
            if (!info) return [];
            var queries = [];
            info.queries.forEach(function (q) {
                if (typeof q === "string" && q.trim() && queries.indexOf(q) === -1) queries.push(q);
            });
            return runAll(queries, function (q) {
                return fetchJson(API_BASE + "search?q=" + encodeURIComponent(q) + "&page=1&type=movieserieslive");
            }).then(function (results) {
                var seen = {};
                var scored = [];
                results.forEach(function (data) {
                    toCandidates(data, isTv).forEach(function (c) {
                        if (seen[c.id]) return;
                        seen[c.id] = true;
                        var best = 0;
                        info.titles.forEach(function (t) { best = Math.max(best, scoreTitleMatch(c.name, t)); });
                        if (best === 0) return;
                        var rank;
                        if (isTv) {
                            if (c.season != null) {
                                if (c.season !== query.season) return;
                                rank = 2;
                            } else {
                                if (!isYearMatch(c.year, info.year)) return;
                                rank = 1;
                            }
                        } else {
                            if (!isYearMatch(c.year, info.year)) return;
                            rank = c.year && info.year && c.year === info.year ? 2 : 1;
                        }
                        scored.push({ c: c, rank: rank, index: scored.length });
                    });
                });
                scored.sort(function (a, b) { return (b.rank - a.rank) || (a.index - b.index); });
                if (!scored.length) return [];
                var pick = scored[0].c;
                return fetchJson(API_BASE + "single_details?type=" + (isTv ? "tvseries" : "movie") + "&id=" + encodeURIComponent(pick.id)).then(function (details) {
                    if (!details || typeof details !== "object") return [];
                    var rows = [];
                    if (isTv) {
                        var seasons = Array.isArray(details.season) ? details.season : [];
                        var found = null;
                        seasons.forEach(function (s, si) {
                            if (found || !s || typeof s !== "object") return;
                            var seasonNumber = numberIn(s.seasons_name) || si + 1;
                            if (pick.season == null && seasonNumber !== query.season) return;
                            (Array.isArray(s.episodes) ? s.episodes : []).forEach(function (e, ei) {
                                if (found || !e || typeof e !== "object") return;
                                var num = numberIn(e.episodes_name) || ei + 1;
                                if (num === query.episode) found = e;
                            });
                        });
                        if (found) rows = buildRows(found.file_url, found.episodes_name, found.file_type, found.subtitle);
                    } else {
                        (Array.isArray(details.videos) ? details.videos : []).forEach(function (v) {
                            if (!v || typeof v !== "object") return;
                            rows = rows.concat(buildRows(v.file_url, v.label, v.file_type, v.subtitle));
                        });
                    }
                    var used = {};
                    var unique = [];
                    rows.forEach(function (row) {
                        if (used[row.url]) return;
                        used[row.url] = true;
                        unique.push(row);
                    });
                    return unique
                        .map(function (row, index) { return { row: row, index: index, height: parseInt(row.quality, 10) || 0 }; })
                        .sort(function (a, b) { return (b.height - a.height) || (a.index - b.index); })
                        .map(function (entry, position) {
                            entry.row.rank = position;
                            return toStream(entry.row);
                        });
                });
            });
        }).then(null, function () {
            return [];
        });
    } catch (e) {
        return Promise.resolve([]);
    }
}

module.exports = { getStreams: getStreams };