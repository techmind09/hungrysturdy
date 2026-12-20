function getStreams(tmdbId, mediaType, season, episode) {
    var BASE_URL = "https://moviedokan.vip";
    var DLDK_URL = "https://dldokan.biz";
    var TMDB_API = "https://api.themoviedb.org/3";
    var TMDB_KEY = (typeof TMDB_API_KEY !== "undefined" && TMDB_API_KEY) || "";
    var USER_AGENT = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/157.0.0.0 Safari/537.36";
    var IS_TV = typeof setTimeout === "undefined" && typeof TextEncoder === "undefined" && typeof crypto === "undefined";
    var HEADERS = {
        "User-Agent": USER_AGENT,
        "Accept": "*/*",
        "Referer": BASE_URL + "/"
    };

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
        if (isTv && (!/^\d+$/.test(String(season)) || !/^\d+$/.test(String(episode)))) return null;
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
            return res && res.ok ? res.json() : null;
        }).then(null, function () {
            return null;
        });
    }

    function fetchText(url, headers) {
        return fetchPage(url, headers).then(function (page) {
            return page ? page.text : "";
        });
    }

    function fetchPage(url, headers) {
        return Promise.resolve().then(function () {
            return fetch(url, { headers: headers || HEADERS });
        }).then(function (res) {
            if (!res || !res.ok) return null;
            return res.text().then(function (text) {
                return { text: text, url: typeof res.url === "string" && /^https?:\/\//.test(res.url) ? res.url : url };
            });
        }).then(null, function () {
            return null;
        });
    }

    function postJson(url, headers, body) {
        return Promise.resolve().then(function () {
            return fetch(url, { method: "POST", headers: headers, body: body });
        }).then(function (res) {
            return res && res.ok ? res.json() : null;
        }).then(null, function () {
            return null;
        });
    }

    function parseJson(text) {
        try {
            return JSON.parse(text);
        } catch (e) {
            return null;
        }
    }

    function decodeEntities(text) {
        return String(text || "")
            .replace(/&#038;/g, "&")
            .replace(/&amp;/g, "&")
            .replace(/&quot;/g, "\"")
            .replace(/&#39;/g, "'")
            .replace(/&lt;/g, "<")
            .replace(/&gt;/g, ">")
            .replace(/\\u0026/g, "&");
    }

    function stripTags(text) {
        return decodeEntities(String(text || "").replace(/<[^>]*>/g, " ")).replace(/\s+/g, " ").trim();
    }

    function toAbsoluteUrl(url, base) {
        var value = decodeEntities(url).trim();
        if (/^https?:\/\//i.test(value)) return value;
        var origin = (/^(https?:\/\/[^\/]+)/i.exec(base) || [])[1] || BASE_URL;
        if (value.indexOf("//") === 0) return "https:" + value;
        if (value.charAt(0) === "/") return origin + value;
        return origin + "/" + value;
    }

    function lastSegment(url) {
        return String(url).split("?")[0].replace(/\/+$/, "").split("/").pop();
    }

    function readAttr(tag, name) {
        var match = new RegExp("\\b" + name + "\\s*=\\s*(\"([^\"]*)\"|'([^']*)')", "i").exec(tag);
        return match ? decodeEntities(match[2] !== undefined ? match[2] : match[3]) : "";
    }

    function normalizeTitle(value) {
        return String(value || "").toLowerCase().replace(/[^a-z0-9\u0900-\u097f\u0980-\u09ff]+/g, " ").replace(/\s+/g, " ").trim();
    }

    function cleanTitle(title) {
        var s = stripTags(title).replace(/[\u200b-\u200f\u2060\ufeff]/g, "");
        var open = s.indexOf("(");
        if (open >= 0 && s.indexOf(")", open) < 0) s = s.substring(0, open);
        s = s.replace(/\([^)]*\)|\[[^\]]*\]/g, " ");
        var previous = null;
        while (previous !== s) {
            previous = s;
            s = s.replace(/\s*[-\u2013]?\s*\b(Full\s*HD|HDTS|HDRip|BluRay|WEB-?DL|WEBRip|HDTC(\s*V\d+)?|HDCam|DVDScr|Bengali\s+Dubbed(\s+Movie)?|Bangla\s+Dubbed(\s+Movie)?|Hindi\s+Dubbed(\s+Movie)?|Dual\s*Audio|(Bengali|Bangla|Hindi|Tamil|Telugu|English|Korean|Chinese|Japanese)\s+(ORG|Dubbed|Not\s+Available)|ORG(\s+(Hindi|Bangla|Bengali|English))?|E-?Subs?|UnCut|Download|\d{3,4}p|4K|x26[45]|H\.?26[45]|HEVC|AAC|MP3|\d{3,4}\s*MB|\d+(\.\d+)?\s*GB|Season\s*\d+|S\d{1,2}(?!\d)|Ep?\s*\d+|Vol\s*\d+)\b.*$/i, " ").replace(/\s+/g, " ").trim();
        }
        return s.replace(/^[\s\-\u2013|:]+|[\s\-\u2013|:]+$/g, "");
    }

    function scoreTitleMatch(candidate, expected) {
        var a = normalizeTitle(cleanTitle(candidate));
        var best = 0;
        if (!a) return 0;
        for (var i = 0; i < expected.length; i++) {
            var b = normalizeTitle(expected[i]);
            if (!b) continue;
            if (a === b) return 2;
            if (a.indexOf(b) === 0 || b.indexOf(a) === 0) best = 1;
        }
        return best;
    }

    function isYearMatch(title, expectedYear) {
        var match = /\((\d{4})\)/.exec(String(title || ""));
        if (!match || !expectedYear) return true;
        return Math.abs(parseInt(match[1], 10) - expectedYear) <= 1;
    }

    function qualityOf(text) {
        var value = String(text || "");
        var match = /(\d{3,4})\s*[pP]/.exec(value);
        var height = match ? parseInt(match[1], 10) : 0;
        if (!height && /4k|2160/i.test(value)) height = 2160;
        if (height >= 2000) return "2160p";
        if (height >= 1000) return "1080p";
        if (height >= 700) return "720p";
        if (height >= 450) return "480p";
        if (height > 0) return "360p";
        return "Auto";
    }

    function rankOf(quality) {
        return { "2160p": 5, "1080p": 4, "720p": 3, "480p": 2, "360p": 1 }[quality] || 0;
    }

    function isWanted(quality) {
        return quality === "Auto" || rankOf(quality) >= 3;
    }

    function unique(list) {
        var seen = {};
        return list.filter(function (value) {
            if (seen[value]) return false;
            seen[value] = true;
            return true;
        });
    }

    function sha256Hex(message) {
        var K = [
            0x428a2f98, 0x71374491, 0xb5c0fbcf, 0xe9b5dba5, 0x3956c25b, 0x59f111f1, 0x923f82a4, 0xab1c5ed5,
            0xd807aa98, 0x12835b01, 0x243185be, 0x550c7dc3, 0x72be5d74, 0x80deb1fe, 0x9bdc06a7, 0xc19bf174,
            0xe49b69c1, 0xefbe4786, 0x0fc19dc6, 0x240ca1cc, 0x2de92c6f, 0x4a7484aa, 0x5cb0a9dc, 0x76f988da,
            0x983e5152, 0xa831c66d, 0xb00327c8, 0xbf597fc7, 0xc6e00bf3, 0xd5a79147, 0x06ca6351, 0x14292967,
            0x27b70a85, 0x2e1b2138, 0x4d2c6dfc, 0x53380d13, 0x650a7354, 0x766a0abb, 0x81c2c92e, 0x92722c85,
            0xa2bfe8a1, 0xa81a664b, 0xc24b8b70, 0xc76c51a3, 0xd192e819, 0xd6990624, 0xf40e3585, 0x106aa070,
            0x19a4c116, 0x1e376c08, 0x2748774c, 0x34b0bcb5, 0x391c0cb3, 0x4ed8aa4a, 0x5b9cca4f, 0x682e6ff3,
            0x748f82ee, 0x78a5636f, 0x84c87814, 0x8cc70208, 0x90befffa, 0xa4506ceb, 0xbef9a3f7, 0xc67178f2
        ];
        var H = [0x6a09e667, 0xbb67ae85, 0x3c6ef372, 0xa54ff53a, 0x510e527f, 0x9b05688c, 0x1f83d9ab, 0x5be0cd19];
        var bytes = [];
        var i;
        var j;
        for (i = 0; i < message.length; i++) bytes.push(message.charCodeAt(i) & 255);
        var bitLength = bytes.length * 8;
        bytes.push(0x80);
        while (bytes.length % 64 !== 56) bytes.push(0);
        bytes.push(0, 0, 0, 0, (bitLength >>> 24) & 255, (bitLength >>> 16) & 255, (bitLength >>> 8) & 255, bitLength & 255);
        function rotr(x, n) {
            return (x >>> n) | (x << (32 - n));
        }
        for (i = 0; i < bytes.length; i += 64) {
            var w = [];
            for (j = 0; j < 16; j++) {
                w[j] = (bytes[i + j * 4] << 24) | (bytes[i + j * 4 + 1] << 16) | (bytes[i + j * 4 + 2] << 8) | bytes[i + j * 4 + 3];
            }
            for (j = 16; j < 64; j++) {
                var s0 = rotr(w[j - 15], 7) ^ rotr(w[j - 15], 18) ^ (w[j - 15] >>> 3);
                var s1 = rotr(w[j - 2], 17) ^ rotr(w[j - 2], 19) ^ (w[j - 2] >>> 10);
                w[j] = (w[j - 16] + s0 + w[j - 7] + s1) | 0;
            }
            var a = H[0];
            var b = H[1];
            var c = H[2];
            var d = H[3];
            var e = H[4];
            var f = H[5];
            var g = H[6];
            var h = H[7];
            for (j = 0; j < 64; j++) {
                var t1 = (h + (rotr(e, 6) ^ rotr(e, 11) ^ rotr(e, 25)) + ((e & f) ^ (~e & g)) + K[j] + w[j]) | 0;
                var t2 = ((rotr(a, 2) ^ rotr(a, 13) ^ rotr(a, 22)) + ((a & b) ^ (a & c) ^ (b & c))) | 0;
                h = g;
                g = f;
                f = e;
                e = (d + t1) | 0;
                d = c;
                c = b;
                b = a;
                a = (t1 + t2) | 0;
            }
            H[0] = (H[0] + a) | 0;
            H[1] = (H[1] + b) | 0;
            H[2] = (H[2] + c) | 0;
            H[3] = (H[3] + d) | 0;
            H[4] = (H[4] + e) | 0;
            H[5] = (H[5] + f) | 0;
            H[6] = (H[6] + g) | 0;
            H[7] = (H[7] + h) | 0;
        }
        return H.map(function (x) {
            return ("00000000" + (x >>> 0).toString(16)).slice(-8);
        }).join("");
    }

    function buildSortTag(rank) {
        var bits = Math.max(0, 11099 - rank).toString(2);
        while (bits.length < 20) bits = "0" + bits;
        return bits.split("").map(function (bit) {
            return bit === "1" ? "\uFEFF" : "\u200B";
        }).join("");
    }

    function makeRow(server, priority, url, quality, isHls, extraHeaders) {
        return { server: server, priority: priority, url: url, quality: quality || "Auto", isHls: !!isHls, extra: extraHeaders || null };
    }

    function fetchTmdbInfo(id, type) {
        return fetchJson(TMDB_API + "/" + type + "/" + id + "?api_key=" + TMDB_KEY, { "User-Agent": USER_AGENT, "Accept": "application/json" }).then(function (data) {
            if (!data || typeof data !== "object") return null;
            var titles = [];
            [data.title, data.name, data.original_title, data.original_name].forEach(function (value) {
                if (typeof value === "string" && value.trim() && titles.indexOf(value.trim()) === -1) titles.push(value.trim());
            });
            if (!titles.length) return null;
            var date = String(data.release_date || data.first_air_date || "");
            return { titles: titles, year: /^\d{4}/.test(date) ? parseInt(date.substring(0, 4), 10) : null };
        });
    }

    function searchSite(title, type) {
        var endpoint = type === "tv" ? "tvshows" : "movies";
        var url = BASE_URL + "/wp-json/wp/v2/" + endpoint + "?search=" + encodeURIComponent(title) + "&per_page=15&_fields=id,link,title";
        return fetchJson(url, { "User-Agent": USER_AGENT, "Accept": "application/json" }).then(function (list) {
            if (!Array.isArray(list)) return [];
            return list.filter(function (item) {
                return item && typeof item.link === "string" && item.link && item.title && typeof item.title.rendered === "string";
            }).map(function (item) {
                return { link: item.link, title: stripTags(item.title.rendered) };
            });
        });
    }

    function findPosts(info, query) {
        return runAll(info.titles.slice(0, 2), function (title) {
            return searchSite(title, query.type);
        }).then(function (lists) {
            var seen = {};
            var scored = [];
            lists.forEach(function (list) {
                (list || []).forEach(function (item) {
                    if (seen[item.link]) return;
                    seen[item.link] = true;
                    var score = scoreTitleMatch(item.title, info.titles);
                    if (score === 0) return;
                    if (query.type === "movie" && !isYearMatch(item.title, info.year)) return;
                    if (query.type === "tv") {
                        var slugSeason = /-s(\d{1,2})(?:[-\/?]|$)/i.exec(item.link);
                        if (slugSeason && parseInt(slugSeason[1], 10) !== query.season) return;
                    }
                    scored.push({ item: item, score: score, index: scored.length });
                });
            });
            return scored.sort(function (a, b) {
                return (b.score - a.score) || (a.index - b.index);
            }).map(function (entry) {
                return entry.item;
            });
        });
    }

    function parseDownloadCards(html) {
        var rows = html.match(/<tr[^>]*download-card[\s\S]*?<\/tr>/gi) || [];
        var seen = {};
        var cards = [];
        rows.forEach(function (rowHtml) {
            var href = /href=["']([^"']*\/links\/[^"']+)["']/i.exec(rowHtml);
            if (!href) return;
            var slug = lastSegment(decodeEntities(href[1]));
            if (!slug || seen[slug]) return;
            seen[slug] = true;
            var q = /<strong[^>]*class=["'][^"']*\bqua\b[^"']*["'][^>]*>([\s\S]*?)<\/strong>/i.exec(rowHtml);
            cards.push({ slug: slug, quality: q ? stripTags(q[1]) : "" });
        });
        return cards;
    }

    function parseSitePage(html, url) {
        var iframe = /<iframe[^>]+src=["']([^"']*dldokan_play[^"']*)["']/i.exec(html);
        var iframeUrl = iframe ? toAbsoluteUrl(iframe[1], url) : null;
        var post = iframeUrl ? /dldokan_play=(\d+)/.exec(iframeUrl) : null;
        var buttons = [];
        (html.match(/<button[^>]*dldokan-ep[^>]*>/gi) || []).forEach(function (tag) {
            var epId = readAttr(tag, "data-ep").trim();
            var label = parseInt(readAttr(tag, "data-label").trim(), 10);
            if (epId) buttons.push({ epId: epId, num: isNaN(label) ? null : label, fileName: readAttr(tag, "title").trim() });
        });
        return { iframeUrl: iframeUrl, postId: post ? post[1] : null, cards: parseDownloadCards(html), buttons: buttons };
    }

    function parseSeriesPage(html) {
        var files = [];
        html.split(/<div class="file-card"/i).slice(1).forEach(function (block) {
            var fileHref = /<a href="(\/file\/[^"]+)"/i.exec(block);
            var name = /<h3>([\s\S]*?)<\/h3>/i.exec(block);
            if (!fileHref || !name) return;
            var seasonMatch = /season-tag[\s\S]*?Season\s*(\d+)/i.exec(block);
            var episodeMatch = /episode-tag[\s\S]*?Episode\s*(\d+)/i.exec(block);
            files.push({
                fileName: stripTags(name[1]),
                season: seasonMatch ? parseInt(seasonMatch[1], 10) : null,
                episode: episodeMatch ? parseInt(episodeMatch[1], 10) : null,
                token: lastSegment(fileHref[1])
            });
        });
        return files;
    }

    function parsePlayerSources(html) {
        var sourceMatch = /window\.__HLS_SOURCES\s*=\s*(\[[^\]]*\])/.exec(html);
        var subMatch = /"subs"\s*:\s*(\[[^\]]*\])/.exec(html);
        var sourceList = sourceMatch ? parseJson(decodeEntities(sourceMatch[1])) : null;
        var subList = subMatch ? parseJson(decodeEntities(subMatch[1])) : null;
        var sources = (Array.isArray(sourceList) ? sourceList : []).filter(function (item) {
            return item && typeof item.url === "string" && item.url;
        }).map(function (item) {
            return { q: typeof item.q === "string" ? item.q.trim() : "", url: item.url };
        });
        var subtitles = (Array.isArray(subList) ? subList : []).filter(function (item) {
            return item && typeof item.src === "string" && /^https?:\/\//.test(item.src);
        }).map(function (item) {
            return { url: item.src, language: String(item.lang || item.l || "Subtitle") };
        });
        return { sources: sources, subtitles: subtitles };
    }

    function resolveHlsUrl(hlsUrl) {
        return fetchJson(hlsUrl + (hlsUrl.indexOf("?") === -1 ? "?" : "&") + "status=1", HEADERS).then(function (json) {
            return json && typeof json.url === "string" && /^https?:\/\//.test(json.url) ? json.url : null;
        });
    }

    function resolveLinksChain(slug) {
        var linksUrl = BASE_URL + "/links/" + slug + "/";
        return fetchText(linksUrl, HEADERS).then(function (html) {
            var ticket = /<a[^>]+id=["']link["'][^>]*href=["']([^"']+)["']/i.exec(html) || /<a[^>]+href=["']([^"']*linkshield[^"']*)["']/i.exec(html);
            if (!ticket) return { ticket: null, chain: null, linksUrl: linksUrl };
            var ticketUrl = toAbsoluteUrl(ticket[1], linksUrl);
            if (/fastdokan/i.test(ticketUrl)) return { ticket: ticketUrl, chain: null, linksUrl: linksUrl };
            return fetchText(ticketUrl, { "User-Agent": USER_AGENT, "Referer": linksUrl }).then(function (shield) {
                var target = /<a[^>]+href=["']([^"']*dldokan[^"']*)["']/i.exec(shield);
                return { ticket: ticketUrl, chain: target ? toAbsoluteUrl(target[1], ticketUrl) : null, linksUrl: linksUrl };
            });
        });
    }

    function loadSeriesFiles(page) {
        return runAll(page.cards.slice(0, 2).map(function (card) { return card.slug; }), function (slug) {
            return resolveLinksChain(slug).then(function (found) {
                if (!found.chain || found.chain.indexOf("dldokan") === -1 || found.chain.indexOf("/series/") === -1) return [];
                return fetchText(found.chain, { "User-Agent": USER_AGENT, "Referer": BASE_URL + "/" }).then(parseSeriesPage);
            });
        }).then(function (lists) {
            var files = [];
            lists.forEach(function (list) {
                (list || []).forEach(function (file) { files.push(file); });
            });
            return files;
        });
    }

    function loadTarget(post, query) {
        return fetchPage(post.link, HEADERS).then(function (page) {
            if (!page) return null;
            var parsed = parseSitePage(page.text, page.url);
            if (query.type === "movie") {
                return { type: "movie", page: parsed, tokens: [], epId: null };
            }
            var slugSeason = /-s(\d{1,2})(?:[-\/?]|$)/i.exec(post.link);
            var buttonSeason = null;
            parsed.buttons.forEach(function (button) {
                var m = /\bS(\d{1,2})-?E/i.exec(button.fileName);
                if (buttonSeason === null && m) buttonSeason = parseInt(m[1], 10);
            });
            var defaultSeason = buttonSeason !== null ? buttonSeason : slugSeason ? parseInt(slugSeason[1], 10) : 1;
            return loadSeriesFiles(parsed).then(function (files) {
                var tokens = [];
                var fileName = "";
                files.forEach(function (file) {
                    if (file.episode !== query.episode) return;
                    if ((file.season !== null ? file.season : defaultSeason) !== query.season) return;
                    tokens.push({ token: file.token, quality: qualityOf(file.fileName) });
                    fileName = fileName || file.fileName;
                });
                var epId = null;
                if (defaultSeason === query.season) {
                    parsed.buttons.forEach(function (button) {
                        if (epId === null && button.num === query.episode) epId = button.epId;
                    });
                }
                if (!tokens.length && epId === null) return null;
                return { type: "ep", page: parsed, tokens: tokens, epId: epId };
            });
        });
    }

    function pickTarget(posts, query) {
        return runAll(posts.slice(0, 3), function (post) {
            return loadTarget(post, query);
        }).then(function (targets) {
            for (var i = 0; i < targets.length; i++) {
                if (targets[i]) return targets[i];
            }
            return null;
        });
    }

    function dldokanHeaders(token) {
        return { "User-Agent": USER_AGENT, "Referer": DLDK_URL + "/file/" + token };
    }

    function ajaxHeaders(token) {
        return {
            "User-Agent": USER_AGENT,
            "Referer": DLDK_URL + "/download/pixeldrain.php?token=" + token,
            "X-Requested-With": "XMLHttpRequest",
            "Accept": "application/json, text/plain, */*",
            "Content-Type": "application/x-www-form-urlencoded"
        };
    }

    function findR2(html) {
        return unique((html.match(/https:\/\/[a-z0-9-]+\.r2\.dev\/[^"'<>\s]+/gi) || []).map(decodeEntities));
    }

    function fetchSection(file, token) {
        return fetchText(DLDK_URL + "/download/" + file + "?token=" + encodeURIComponent(token), dldokanHeaders(token)).then(function (html) {
            return /Just a moment|Attention Required/.test(html) ? "" : html;
        });
    }

    function sectionInstant(token, quality) {
        return fetchSection("instant.php", token).then(function (html) {
            return findR2(html).slice(0, 1).map(function (url) {
                return makeRow("Instant", 8, url, quality, false);
            });
        });
    }

    function sectionCloud(token, quality) {
        return fetchSection("fastcloud.php", token).then(function (html) {
            var urls = findR2(html);
            return urls.map(function (url, i) {
                return makeRow("Cloud" + (urls.length > 1 ? " " + (i + 1) : ""), 7, url, quality, false);
            });
        });
    }

    function sectionFast(token, quality) {
        return postJson(DLDK_URL + "/download/fastdl.php?go=1&token=" + encodeURIComponent(token), {
            "User-Agent": USER_AGENT,
            "Referer": DLDK_URL + "/file/" + token,
            "X-Requested-With": "XMLHttpRequest",
            "Content-Type": "application/x-www-form-urlencoded"
        }, "").then(function (json) {
            var landing = json && (json.url || json.download_url);
            if (typeof landing !== "string" || !/^https?:\/\//.test(landing)) return [];
            return fetchText(landing, dldokanHeaders(token)).then(function (html) {
                var google = /https:\/\/video-downloads\.googleusercontent\.com\/[^"'<>\s]+/.exec(html);
                var direct = google ? null : /href="(https:\/\/[^"]+\.(?:mkv|mp4|avi|webm)[^"]*)"/i.exec(html);
                var url = google ? google[0] : direct ? direct[1] : "";
                return url ? [makeRow("Fast", 6, decodeEntities(url), quality, false)] : [];
            });
        });
    }

    function sectionOnlinePlay(token, quality) {
        return fetchSection("player1.php", token).then(function (html) {
            var text = decodeEntities(html);
            var hls = /DEFAULT_URL\s*=\s*"([^"]+)"/.exec(text);
            var fast = /FAST\s*=\s*\{[^}]*file\s*:\s*"([^"]+)"/.exec(text);
            var out = [];
            if (hls && /^https?:\/\//.test(hls[1])) out.push(makeRow("Online Play", 5, hls[1], quality, true));
            if (fast && /^https?:\/\//.test(fast[1])) out.push(makeRow("Online Play Fast", 4, fast[1], quality, false));
            return out;
        });
    }

    function pollMirrors(token, jobId, attempt) {
        if (attempt >= 3) return Promise.resolve(null);
        return postJson(DLDK_URL + "/download/pixeldrain.php?token=" + encodeURIComponent(token), ajaxHeaders(token), "ajax_action=job_status&job=" + encodeURIComponent(jobId)).then(function (status) {
            if (status && status.urls && typeof status.urls === "object" && Object.keys(status.urls).length) return status;
            return pollMirrors(token, jobId, attempt + 1);
        });
    }

    function startMirrors(token) {
        return postJson(DLDK_URL + "/download/pixeldrain.php?token=" + encodeURIComponent(token), ajaxHeaders(token), "ajax_action=start_transfer").then(function (json) {
            if (!json) return null;
            if (typeof json.jobId === "string" && json.jobId) return pollMirrors(token, json.jobId, 0);
            return json;
        });
    }

    function collectGoFileLinks(node, out) {
        if (!node || typeof node !== "object") return;
        if (typeof node.link === "string" && /^https?:\/\//.test(node.link)) out.push({ url: node.link, name: String(node.name || "") });
        if (node.children && typeof node.children === "object") {
            Object.keys(node.children).forEach(function (key) {
                collectGoFileLinks(node.children[key], out);
            });
        }
    }

    function resolveGoFile(pageUrl, quality) {
        var code = /gofile\.io\/d\/([A-Za-z0-9]{6,16})/.exec(pageUrl);
        if (!code) return Promise.resolve([]);
        var contentId = code[1];
        return postJson("https://api.gofile.io/accounts", { "User-Agent": USER_AGENT, "Content-Type": "application/json" }, "{}").then(function (account) {
            var accountToken = account && account.data && account.data.token;
            if (typeof accountToken !== "string" || !accountToken) return [];
            var bucket = Math.floor(new Date().getTime() / 1000 / 14400);
            var wt = sha256Hex(USER_AGENT + "::en-US::" + contentId + "::" + bucket + "::" + "12af056dacea0b");
            return fetchJson("https://api.gofile.io/contents/" + contentId + "?wt=" + wt, {
                "User-Agent": USER_AGENT,
                "Authorization": "Bearer " + accountToken,
                "Accept-Language": "en-US",
                "Accept": "application/json"
            }).then(function (json) {
                if (!json || json.status !== "ok") return [];
                var links = [];
                collectGoFileLinks(json.data, links);
                return links.filter(function (link) {
                    return link.url.indexOf("gofile.io") !== -1;
                }).map(function (link) {
                    return makeRow("GoFile", 3, link.url, quality !== "Auto" ? quality : qualityOf(link.name), false, { "Cookie": "accountToken=" + accountToken });
                });
            });
        });
    }

    function resolveBuzzHeavier(pageUrl, quality) {
        var origin = (/^(https?:\/\/[^\/]+)/i.exec(pageUrl) || [])[1];
        var fileId = lastSegment(pageUrl);
        if (!origin || !fileId) return Promise.resolve([]);
        var filePage = origin + "/" + fileId;
        return fetchText(filePage, HEADERS).then(function (html) {
            var hx = /<a[^>]*hx-get=["']([^"']*download[^"']*)["']/i.exec(html);
            if (!hx) return [];
            var tokenUrl = toAbsoluteUrl(hx[1], filePage);
            return fetch(tokenUrl, {
                headers: {
                    "User-Agent": USER_AGENT,
                    "Accept": "*/*",
                    "Referer": filePage,
                    "HX-Request": "true",
                    "HX-Current-URL": filePage
                }
            }).then(function (res) {
                var direct = res && res.headers && (res.headers.get("HX-Redirect") || res.headers.get("hx-redirect"));
                return typeof direct === "string" && /^https?:\/\//.test(direct) ? [makeRow("Buzzheavier", 2, direct, quality, false)] : [];
            });
        });
    }

    function sectionMirrors(token, quality) {
        return startMirrors(token).then(function (json) {
            var urls = json && json.urls && typeof json.urls === "object" ? json.urls : null;
            if (!urls) return [];
            var pixeldrain = typeof urls.pixeldrain === "string" ? decodeEntities(urls.pixeldrain) : "";
            var gofile = typeof urls.gofile === "string" ? decodeEntities(urls.gofile) : "";
            var buzz = typeof urls.buzzheavier === "string" ? decodeEntities(urls.buzzheavier) : "";
            var out = [];
            if (/^https?:\/\//.test(pixeldrain)) {
                out.push(makeRow("Pixeldrain", 3, pixeldrain.indexOf("pixeldrain") !== -1 ? "https://pixeldrain.com/api/file/" + lastSegment(pixeldrain) + "?download" : pixeldrain, quality, false));
            }
            return runAll([
                function () { return /^https?:\/\//.test(gofile) ? resolveGoFile(gofile, quality) : []; },
                function () { return /^https?:\/\//.test(buzz) ? resolveBuzzHeavier(buzz, quality) : []; }
            ], function (job) {
                return job();
            }).then(function (lists) {
                lists.forEach(function (list) {
                    (list || []).forEach(function (r) { out.push(r); });
                });
                return out;
            });
        });
    }

    function collectFileRows(token, quality) {
        return runAll([sectionInstant, sectionCloud, sectionFast, sectionOnlinePlay, sectionMirrors], function (section) {
            return section(token, quality);
        }).then(flattenRows);
    }

    function flattenRows(lists) {
        var out = [];
        lists.forEach(function (list) {
            (list || []).forEach(function (r) { out.push(r); });
        });
        return out;
    }

    function extractGdflix(html, pageUrl) {
        var base = (/^(https?:\/\/[^\/]+)/i.exec(pageUrl) || [])[1];
        if (!base) return Promise.resolve([]);
        var nameMatch = /Name\s*:\s*([^<\n]+)/i.exec(html);
        var quality = qualityOf(nameMatch ? nameMatch[1] : "");
        var anchors = [];
        var re = /<a\b[^>]*href=["']([^"']+)["'][^>]*>([\s\S]*?)<\/a>/gi;
        var m;
        while ((m = re.exec(html)) !== null) {
            anchors.push({ link: decodeEntities(m[1]).trim(), text: stripTags(m[2]) });
        }
        return runAll(anchors, function (anchor) {
            if (!anchor.link || !anchor.text) return [];
            var abs = toAbsoluteUrl(anchor.link, pageUrl);
            if (/DIRECT SERVER/i.test(anchor.text)) return [makeRow("GDFlix", 6, abs, quality, false, { "Referer": base })];
            if (/CLOUD DOWNLOAD/i.test(anchor.text)) return [makeRow("GDFlix R2", 6, abs, quality, false, { "Referer": base })];
            if (/FSL/i.test(anchor.text)) return [makeRow("GDFlix FSL", 5, abs, quality, false, { "Referer": base })];
            if (/pixeldra/i.test(anchor.link)) {
                return [makeRow("Pixeldrain", 3, (/^(https?:\/\/[^\/]+)/i.exec(abs) || [])[1] + "/api/file/" + lastSegment(abs) + "?download", quality, false)];
            }
            if (/FAST CLOUD|ZIPDISK/i.test(anchor.text) || /\/cflare\//i.test(abs)) {
                return fetchText(abs, { "User-Agent": USER_AGENT, "Referer": pageUrl }).then(function (sub) {
                    var out = [];
                    var subRe = /<a\b[^>]*class=["'][^"']*btn-success[^"']*["'][^>]*href=["']([^"']+)["']|<a\b[^>]*href=["']([^"']+)["'][^>]*class=["'][^"']*btn-success[^"']*["']/gi;
                    var s;
                    while ((s = subRe.exec(sub)) !== null) {
                        var dl = decodeEntities(s[1] || s[2]).trim().replace(/\.zip(?=\?|$)/i, "");
                        if (/^https?:\/\//.test(dl)) out.push(makeRow("GDFlix Fast Cloud", 6, dl.replace(/ /g, "%20"), quality, false, { "Referer": base }));
                    }
                    return out;
                });
            }
            return [];
        }).then(flattenRows);
    }

    function fastdokanRows(ticketUrl, linksUrl) {
        return fetchText(ticketUrl, { "User-Agent": USER_AGENT, "Referer": linksUrl }).then(function (portal) {
            var view = /<a[^>]+href=["']([^"']*views[^"']*)["']/i.exec(portal);
            if (!view) return [];
            var viewUrl = toAbsoluteUrl(view[1], ticketUrl);
            return fetchText(viewUrl, { "User-Agent": USER_AGENT, "Referer": ticketUrl }).then(function (html) {
                var buttons = html.match(/<button[^>]*core-button[\s\S]*?<\/button>/gi) || [];
                var urls = [];
                buttons.forEach(function (button) {
                    var href = /href=["']([^"']+)["']/i.exec(button);
                    if (href && /gdlink|gdflix/i.test(href[1])) urls.push(toAbsoluteUrl(href[1], viewUrl));
                });
                return runAll(unique(urls), function (url) {
                    return fetchPage(url, { "User-Agent": USER_AGENT, "Referer": "https://fastdokan.top/" }).then(function (page) {
                        return page ? extractGdflix(page.text, page.url) : [];
                    });
                }).then(flattenRows);
            });
        });
    }

    function fallbackRows(target, query) {
        return runAll(target.page.cards, function (card) {
            if (!isWanted(qualityOf(card.quality))) return [];
            return resolveLinksChain(card.slug).then(function (found) {
                if (query.type === "movie" && found.ticket && /fastdokan/i.test(found.ticket)) {
                    return fastdokanRows(found.ticket, found.linksUrl);
                }
                if (!found.chain || found.chain.indexOf("/file/") === -1) return [];
                return collectFileRows(lastSegment(found.chain), qualityOf(card.quality));
            });
        }).then(flattenRows);
    }

    function collectStreams(target, query) {
        var page = target.page;
        var playerUrl = target.type === "ep" && page.postId && target.epId
            ? BASE_URL + "/?dldokan_play=" + page.postId + "&ep=" + target.epId
            : page.iframeUrl;
        var playerJob = playerUrl ? fetchText(playerUrl, { "User-Agent": USER_AGENT, "Referer": BASE_URL + "/" }) : Promise.resolve("");
        return playerJob.then(function (html) {
            var player = parsePlayerSources(html);
            var tokens = target.tokens.slice();
            return runAll(player.sources, function (source) {
                return resolveHlsUrl(source.url).then(function (url) {
                    var tokenMatch = /token=([^&\s"']+)/.exec(source.url);
                    return { url: url, quality: qualityOf(source.q), token: tokenMatch ? tokenMatch[1] : null };
                });
            }).then(function (resolved) {
                var rows = [];
                (resolved || []).forEach(function (entry) {
                    if (!entry) return;
                    if (entry.url) rows.push(makeRow("HLS", 9, entry.url, entry.quality, true));
                    if (entry.token) tokens.push({ token: entry.token, quality: entry.quality });
                });
                var seen = {};
                var jobs = tokens.filter(function (job) {
                    if (!isWanted(job.quality) || seen[job.token]) return false;
                    seen[job.token] = true;
                    return true;
                }).sort(function (a, b) {
                    return rankOf(b.quality) - rankOf(a.quality);
                }).slice(0, 3);
                var work = jobs.length ? runAll(jobs, function (job) {
                    return collectFileRows(job.token, job.quality);
                }).then(flattenRows) : fallbackRows(target, query);
                return work.then(function (fileRows) {
                    return { rows: rows.concat(fileRows), subtitles: player.subtitles };
                });
            });
        });
    }

    function toStream(entry, subtitles) {
        var label = "MovieDokan" + " \u2022 " + entry.server + " \u2022 " + entry.quality;
        var headers = { "User-Agent": USER_AGENT, "Referer": BASE_URL + "/" };
        if (entry.extra) {
            Object.keys(entry.extra).forEach(function (key) { headers[key] = entry.extra[key]; });
        }
        var tag = IS_TV && mediaType === "tv" ? "" : buildSortTag(rankOf(entry.quality) * 10 + entry.priority);
        var stream = {
            name: tag + label,
            title: tag + label,
            url: entry.url,
            quality: entry.quality,
            headers: headers
        };
        if (entry.isHls) stream.type = "hls";
        if (subtitles.length) stream.subtitles = subtitles;
        return stream;
    }

    try {
        var query = buildQuery();
        if (!query) return Promise.resolve([]);

        return fetchTmdbInfo(query.id, query.type).then(function (info) {
            if (!info) return [];
            return findPosts(info, query).then(function (posts) {
                if (!posts.length) return [];
                return pickTarget(posts, query).then(function (target) {
                    if (!target) return [];
                    return collectStreams(target, query).then(function (result) {
                        var seen = {};
                        return result.rows.filter(function (entry) {
                            if (!entry || !isWanted(entry.quality) || !/^https?:\/\//.test(entry.url) || seen[entry.url]) return false;
                            seen[entry.url] = true;
                            return true;
                        }).map(function (entry, index) {
                            return { entry: entry, index: index };
                        }).sort(function (a, b) {
                            var ra = rankOf(a.entry.quality) * 10 + a.entry.priority;
                            var rb = rankOf(b.entry.quality) * 10 + b.entry.priority;
                            return (rb - ra) || (a.index - b.index);
                        }).map(function (item) {
                            return toStream(item.entry, result.subtitles);
                        });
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