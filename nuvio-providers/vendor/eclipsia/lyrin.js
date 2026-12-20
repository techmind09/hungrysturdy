function getStreams(tmdbId, mediaType, season, episode) {
    var BASE_URL = "https://mlsbd.co";
    var TMDB_API = "https://api.themoviedb.org/3";
    var TMDB_KEY = (typeof TMDB_API_KEY !== "undefined" && TMDB_API_KEY) || "";
    var USER_AGENT = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36";
    var IS_TV = typeof setTimeout === "undefined" && typeof TextEncoder === "undefined" && typeof crypto === "undefined";

    mediaType = String(mediaType || "").toLowerCase().trim();
    if (mediaType === "series" || mediaType === "show" || mediaType === "other") mediaType = "tv";
    var isTv = mediaType === "tv";

    function runAll(list, fn) {
        function call(item) {
            return Promise.resolve().then(function () { return fn(item); });
        }
        if (!IS_TV) {
            return Promise.all(list.map(function (item) { return call(item).then(null, function () { return null; }); }));
        }
        var results = [];
        return list.reduce(function (chain, item) {
            return chain.then(function () {
                return call(item).then(function (r) { results.push(r); }, function () { results.push(null); });
            });
        }, Promise.resolve()).then(function () { return results; });
    }

    function each(list, fn) {
        return runAll(list, fn).then(function (results) {
            return [].concat.apply([], results.filter(Boolean)).filter(Boolean);
        });
    }

    function hdr(extra) {
        var headers = { "User-Agent": USER_AGENT };
        for (var key in extra) headers[key] = extra[key];
        return headers;
    }

    function req(url, options) {
        options = options || {};
        var init = { method: options.method || (options.json ? "POST" : "GET"), headers: hdr(options.headers) };
        if (options.json) {
            init.body = JSON.stringify(options.json);
            init.headers["Content-Type"] = "application/json";
        }
        return Promise.resolve().then(function () {
            return fetch(url, init);
        }).then(function (response) {
            return response.text().then(null, function () { return ""; }).then(function (body) {
                return { status: response.status, body: body, url: response.url || url, headers: response.headers };
            });
        }).then(null, function () {
            return null;
        });
    }

    function getHtml(url, referer) {
        return req(url, {
            headers: { "Accept": "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8", "Referer": referer || baseOf(url) + "/" }
        }).then(function (r) {
            return r && r.status >= 200 && r.status < 300 ? r.body : null;
        });
    }

    function getJson(url, headers, payload) {
        return req(url, { headers: headers, json: payload }).then(function (r) {
            if (!r || (!payload && (r.status < 200 || r.status >= 300))) return null;
            try {
                return JSON.parse(r.body);
            } catch (error) {
                return null;
            }
        });
    }

    function finalUrl(url, referer) {
        return req(url, { method: "HEAD", headers: { "Referer": referer || baseOf(url) + "/" } }).then(function (r) {
            return r ? r.url : url;
        });
    }

    function headerOf(response, name) {
        return response && response.headers && response.headers.get ? response.headers.get(name) : null;
    }

    function sleep(ms) {
        return typeof setTimeout === "undefined" ? Promise.resolve() : new Promise(function (resolve) { setTimeout(resolve, ms); });
    }

    function baseOf(url) {
        var match = String(url || "").match(/^(https?:\/\/[^\/\s?#]+)/i);
        return match ? match[1] : "";
    }

    function absolute(link, base) {
        if (/^https?:\/\//i.test(link)) return link;
        if (link.indexOf("//") === 0) return "https:" + link;
        return base + (link.indexOf("/") === 0 ? "" : "/") + link;
    }

    function textOf(html) {
        return String(html == null ? "" : html).replace(/<[^>]+>/g, " ")
            .replace(/&#(\d+);/g, function (m, n) { return String.fromCharCode(parseInt(n, 10)); })
            .replace(/&#x([0-9a-f]+);/gi, function (m, n) { return String.fromCharCode(parseInt(n, 16)); })
            .replace(/&quot;/g, "\"").replace(/&lt;/g, "<").replace(/&gt;/g, ">").replace(/&nbsp;/g, " ").replace(/&amp;/g, "&")
            .replace(/\s+/g, " ").trim();
    }

    function attr(tag, name) {
        var match = tag.match(new RegExp("\\s" + name + "=\"([^\"]*)\""));
        return match ? match[1].replace(/&amp;/g, "&") : "";
    }

    function anchors(html) {
        var out = [];
        var pattern = /<a\b([^>]*)>([\s\S]*?)<\/a>/gi;
        var match;
        while ((match = pattern.exec(html)) !== null) {
            var tag = "<a" + match[1] + ">";
            out.push({ tag: tag, href: attr(tag, "href").trim(), text: textOf(match[2]), inner: match[2] });
        }
        return out;
    }

    function hasClass(tag, name) {
        return new RegExp("\\b" + name + "\\b").test(attr(tag, "class"));
    }

    function normalizeTitle(value) {
        return String(value == null ? "" : value).toLowerCase().replace(/[^a-z0-9]+/g, " ").trim();
    }

    function qualityFrom(text) {
        var value = String(text == null ? "" : text).toLowerCase();
        return /2160|4k/.test(value) ? "2160p" : /1080/.test(value) ? "1080p" : /720/.test(value) ? "720p" : null;
    }

    function b64(text) {
        var alphabet = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/";
        var out = "";
        var buffer = 0;
        var bits = 0;
        for (var i = 0; i < text.length; i++) {
            var index = alphabet.indexOf(text.charAt(i));
            if (index === -1) continue;
            buffer = (buffer << 6) | index;
            bits += 6;
            if (bits >= 8) {
                bits -= 8;
                out += String.fromCharCode((buffer >> bits) & 255);
                buffer &= (1 << bits) - 1;
            }
        }
        return out;
    }

    function pixeldrainApi(link) {
        return baseOf(link) + "/api/file/" + link.split("?")[0].replace(/\/+$/, "").split("/").pop() + "?download";
    }

    function maker(server, fileName, size, headers) {
        return function (url) {
            return { url: url, server: server, fileName: textOf(fileName), size: size, headers: headers };
        };
    }

    function extractGdflix(url, html) {
        var base = baseOf(url);
        var name = (html.match(/list-group-item[^>]*>\s*Name\s*:\s*([^<]+)/i) || [])[1];
        var size = (html.match(/list-group-item[^>]*>\s*Size\s*:\s*([^<]+)/i) || [])[1];
        var mk = maker("Gdflix", name, size, { "Referer": base });
        var mkCfb = maker("GdFlix [CFB]", name, size, { "Referer": base });
        var jobs = [];
        anchors(html).forEach(function (a) {
            if (!a.href || !a.text || /Instant DL/i.test(a.text)) return;
            var abs = absolute(a.href, base);
            if (/DIRECT SERVER/i.test(a.text)) {
                jobs.push(function () { return mk(abs); });
            } else if (/CLOUD DOWNLOAD/i.test(a.text)) {
                jobs.push(function () { return finalUrl(abs).then(mk); });
            } else if (/FAST CLOUD|ZIPDISK/i.test(a.text) || /\/cflare\//i.test(abs)) {
                jobs.push(function () {
                    return getHtml(abs).then(function (page) {
                        if (!page) return [];
                        var found = anchors(page).filter(function (b) { return hasClass(b.tag, "btn-success"); });
                        if (!found.length && page.indexOf("card-body") >= 0) found = anchors(page.slice(page.indexOf("card-body")));
                        return found.map(function (b) {
                            var link = b.href.replace(/\.zip(?=\?|$)/i, "").replace(/ /g, "%20");
                            return /^https?:\/\//i.test(link) && mk(link);
                        });
                    });
                });
            } else if (/FSL/i.test(a.text)) {
                jobs.push(function () { return mk(abs); });
            } else if (/pixeldra/i.test(a.href)) {
                jobs.push(function () { return mk(pixeldrainApi(a.href)); });
            }
        });
        if (url.indexOf("/file/") >= 0) {
            ["1", "2"].forEach(function (type) {
                jobs.push(function () {
                    return getHtml(url.replace("/file/", "/wfile/") + "?type=" + type).then(function (page) {
                        var links = page ? anchors(page).filter(function (b) { return b.href && hasClass(b.tag, "btn-success"); }) : [];
                        return each(links, function (b) { return finalUrl(absolute(b.href, base)).then(mkCfb); });
                    });
                });
            });
        }
        return each(jobs, function (job) { return job(); });
    }

    function extractGdx(url, html) {
        var base = baseOf(url);
        var id = (url.match(/\/file\/([A-Za-z0-9]+)\//) || [])[1] || url.split("?")[0].replace(/\/+$/, "").split("/").pop();
        var title = html.match(/<title[^>]*>([\s\S]*?)<\/title>/i);
        var mk = maker("Gdxfiles", title ? textOf(title[1]).split(" |")[0] : id);
        var hrefs = anchors(html).map(function (a) { return a.href; });
        function route(part) {
            var found = hrefs.filter(function (h) { return h.indexOf(part) >= 0; })[0];
            return found && absolute(found, base);
        }
        var r2 = route("/file/r2/" + id + "?hash=");
        var watch = route("/file/" + id + "/watch?hash=");
        var pixeldrain = route("/file/pixeldrain/" + id + "?hash=");
        var jobs = [];
        if (r2) {
            jobs.push(function () {
                return getHtml(r2).then(function (page) {
                    var hash = page && page.match(/download\?hash=([a-f0-9]{32})/);
                    if (!hash) return [];
                    var download = base + "/file/r2/" + id + "/download?hash=" + hash[1];
                    return finalUrl(download).then(function (resolved) { return resolved !== download && mk(resolved); });
                });
            });
        }
        if (watch) {
            jobs.push(function () {
                return getHtml(watch).then(function (page) {
                    var clean = (page || "").replace(/\\\//g, "/").replace(/\\u0026/g, "&").replace(/&amp;/g, "&");
                    var m = clean.match(/(?:const|var|let)?\s*SRC\s*=\s*["']([^"']+)["']/) || clean.match(/https:\/\/[a-z0-9]+\.r2\.cloudflarestorage\.com\/[^"'\\\s]+/);
                    var link = m && (m[1] || m[0]);
                    return /^https?:\/\//.test(link || "") && mk(link);
                });
            });
        }
        if (pixeldrain) {
            jobs.push(function () {
                var host = (pixeldrain.match(/\/file\/pixeldrain\/([^\/?#']+)/) || [])[1] || id;
                return (function poll(n) {
                    return getJson(base + "/file/pixeldrain/" + host + "/status").then(function (body) {
                        if (body && body.status === "completed") {
                            var dl = String(body.download_url || "");
                            return /^https?:\/\//.test(dl) && mk(baseOf(dl) + "/api/filesystem/" + dl.replace(/\/+$/, "").split("/").pop());
                        }
                        return body && body.status === "processing" && n < 2 ? sleep(5000).then(function () { return poll(n + 1); }) : [];
                    });
                })(0);
            });
        }
        return each(jobs, function (job) { return job(); });
    }

    function filepressHeaders(base, id) {
        return { "Accept": "application/json, text/plain, */*", "Origin": base, "Referer": base + "/file/" + id };
    }

    function extractFilepress(url, id, details) {
        var base = baseOf(url);
        var headers = filepressHeaders(base, id);
        var data = details.data || {};
        var name = data.name || data.fileName || "";
        function body(value) {
            return { id: value, method: "gpixelFastDownload", captchaValue: "" };
        }
        function stage1(n) {
            if (n >= 3) return Promise.resolve(null);
            return getJson(base + "/api/file/downlaod/", headers, body(id)).then(function (init) {
                var value = init && init.status === true ? init.data : null;
                if (typeof value === "string") return /^https?:\/\//i.test(value) ? { direct: value } : /^[0-9a-f]{24}$/.test(value) ? { job: value } : null;
                return sleep(4000).then(function () { return stage1(n + 1); });
            });
        }
        function stage2(job, n) {
            if (n >= 5) return [];
            return getJson(base + "/api/file/downlaod2/", headers, body(job)).then(function (res) {
                var link = res && res.status === true && res.data;
                return /^https?:\/\//i.test(link || "") ? maker("Filepress", name)(link) : sleep(5000).then(function () { return stage2(job, n + 1); });
            });
        }
        return each([
            function () {
                return getJson(base + "/file/video/" + id + "/", headers).then(function (res) {
                    if (!res || res.status !== true) return [];
                    var info = res.data || {};
                    var mk = maker("Filepress", info.name || name);
                    var sources = (info.thirdPartyDetails || []).slice(0, 3);
                    return each(sources.map(function (s, i) { return i; }), function (i) {
                        var code = sources[i].filecode || sources[i].fileCode;
                        if ((sources[i].type === "FASTCDN" || sources[i].type === "RCLOUD") && /^https?:\/\//i.test(code || "")) return mk(code);
                        return getJson(base + "/file/video/" + i + "/" + id, headers).then(function (r) {
                            var link = r && r.status === true && r.data && r.data.url;
                            return /^https?:\/\//.test(link || "") && mk(link);
                        });
                    });
                });
            },
            function () {
                return stage1(0).then(function (r) {
                    return !r ? [] : r.direct ? maker("Filepress", name)(r.direct) : stage2(r.job, 0);
                });
            }
        ], function (job) { return job(); });
    }

    function extractMulticloud(url, html) {
        var streamSrc = /streamSrc\s*=\s*["']([^"']+)["']/;
        var title = html.match(/<title[^>]*>([\s\S]*?)<\/title>/i);
        var icon = html.match(/class="[^"]*\bfile-icon-name\b[^"]*"[^>]*\stitle="([^"]*)"/i);
        var mk = maker("Multicloud", icon && icon[1].trim() ? icon[1].trim() : title ? textOf(title[1]).split(" -")[0].trim() : "");
        if (url.indexOf("/watch/") >= 0) {
            var direct = html.match(streamSrc);
            return Promise.resolve(direct ? [mk(direct[1])] : []);
        }
        var jobs = [];
        anchors(html).forEach(function (a) {
            if (!hasClass(a.tag, "premium-btn") || !a.href) return;
            var wrapper = a.inner.match(/btn-text-wrapper[^>]*>([\s\S]*?)<\/[a-z0-9]+>/i);
            var text = wrapper ? textOf(wrapper[1]) : a.text;
            var link = absolute(a.href, baseOf(url));
            function is(re, fragment) {
                return re.test(text) || link.indexOf(fragment) >= 0;
            }
            if (/GDFlix/i.test(text)) return;
            if (is(/Watch Online/i, "/watch/")) {
                jobs.push(function () {
                    return getHtml(link).then(function (page) {
                        var m = page && page.match(streamSrc);
                        return m && mk(m[1]);
                    });
                });
            } else if (is(/Instant/i, "reqinstant.")) {
                jobs.push(function () {
                    return getJson(link + (link.indexOf("?") >= 0 ? "&api=1" : "?api=1")).then(function (json) {
                        var next = json && json.success === true && /^https?:\/\//.test(json.finalUrl || "") ? json.finalUrl : null;
                        return next && getHtml(next).then(function (page) {
                            var m = page && page.match(/href=["'](https:\/\/[a-z0-9.-]*googleusercontent\.com\/[^"']+)["']/i);
                            return m && mk(m[1].replace(/&amp;/g, "&"));
                        });
                    });
                });
            } else if (is(/Turbo/i, "multidownload.")) {
                jobs.push(function () { return mk(link); });
            } else if (is(/GDbazar/i, "gdbazar.")) {
                jobs.push(function () {
                    var gbase = baseOf(link);
                    var code = link.split("?")[0].replace(/\/+$/, "").split("/").pop();
                    var video = gbase + "/video/" + code;
                    function ready(n) {
                        return req(video, { method: "HEAD" }).then(function (res) {
                            var type = String(headerOf(res, "content-type") || "");
                            if (res && (type.indexOf("video/") === 0 || type.indexOf("matroska") >= 0)) return mk(video);
                            return n >= 3 ? [] : sleep(8000).then(function () { return ready(n + 1); });
                        });
                    }
                    return getHtml(gbase + "/file/" + code).then(function () { return ready(0); });
                });
            } else if (is(/Pixeldrain/i, "pixeldra.")) {
                jobs.push(function () {
                    return finalUrl(link).then(function (resolved) {
                        return /pixeldrain/i.test(resolved) && mk(pixeldrainApi(resolved));
                    });
                });
            } else if (is(/FilePress/i, "filebee.") || link.indexOf("filepress.") >= 0) {
                jobs.push(function () {
                    return finalUrl(link).then(function (resolved) { return routeLink(resolved || link); });
                });
            }
        });
        return each(jobs, function (job) { return job(); });
    }

    function extractHubcloud(url, html) {
        var base = baseOf(url);
        var link = "";
        if (/\/video\//i.test(url)) {
            link = ((html.match(/class="[^"]*\bvd\b[^"]*"[\s\S]*?<center>\s*<a\b[^>]*\shref="([^"]*)"/i) || [])[1] || "").replace(/&amp;/g, "&");
        } else if (/vcloud/i.test(url)) {
            var twice = html.match(/var\s+url\s*=\s*atob\s*\(\s*atob\s*\(\s*['"]([^'"]+)['"]\s*\)\s*\)/);
            link = twice ? b64(b64(twice[1])) : "";
        } else {
            link = (html.match(/var url = '([^']*)'/) || [])[1] || "";
        }
        if (!link) return Promise.resolve([]);
        if (link.indexOf("https://") !== 0) link = base + link;
        return getHtml(link, url).then(function (page) {
            if (!page) return [];
            var header = (page.match(/card-header[^>]*>([\s\S]*?)<\/div>/) || [])[1];
            var mk = maker("HubCloud", header, "", { "Referer": base });
            var jobs = [];
            anchors(page).forEach(function (a) {
                if (!hasClass(a.tag, "btn") || !a.href) return;
                var target = a.href;
                if (/FSL Server|FSLv2|Mega Server|Download File/.test(a.text)) {
                    jobs.push(function () { return mk(target); });
                } else if (/BuzzServer/.test(a.text)) {
                    jobs.push(function () {
                        return req(target + "/download", { headers: { "Referer": target } }).then(function (res) {
                            var redirect = headerOf(res, "hx-redirect");
                            return redirect && mk(baseOf(target) + redirect);
                        });
                    });
                } else if (/pixeldra/i.test(target)) {
                    jobs.push(function () { return mk(/download/i.test(target) ? target : pixeldrainApi(target)); });
                } else if (/Server : 10Gbps/.test(a.text)) {
                    jobs.push(function () {
                        return finalUrl(target, base).then(function (resolved) {
                            resolved = resolved || target;
                            return mk(resolved.indexOf("link=") >= 0 ? resolved.slice(resolved.indexOf("link=") + 5) : resolved);
                        });
                    });
                }
            });
            return each(jobs, function (job) { return job(); });
        });
    }

    function resolveHub(link) {
        return getHtml(link).then(function (html) {
            if (!html) return [];
            var seen = {};
            var targets = anchors(html).map(function (a) { return a.href; }).filter(function (href) {
                var host = baseOf(href);
                if (!host || seen[href] || host === baseOf(link) || host === BASE_URL) return false;
                if (/t\.me|telegram|facebook|twitter|instagram|youtube|whatsapp|imdb/i.test(host)) return false;
                return (seen[href] = true);
            });
            return each(targets, routeLink);
        });
    }

    function routeLink(link) {
        if (/pixeldra/i.test(link)) return Promise.resolve({ url: pixeldrainApi(link), server: "Pixeldrain" });
        if (/\.(?:mkv|mp4|webm|ts)$/i.test(link.split("?")[0].split("#")[0])) return Promise.resolve({ url: link, server: "Direct" });
        if (/savelinks/i.test(link)) return resolveHub(link);
        return getHtml(link).then(function (html) {
            if (html == null) return [];
            if (/list-group-item[^>]*>\s*Name\b/i.test(html)) return extractGdflix(link, html);
            if (/href="[^"]*hash=/i.test(html)) return extractGdx(link, html);
            if (/premium-btn/.test(html)) return extractMulticloud(link, html);
            if (/hubcloud|vcloud/i.test(baseOf(link)) || (/\/video\//i.test(link) && /class="[^"]*\bvd\b/.test(html))) return extractHubcloud(link, html);
            var id = link.match(/([0-9a-fA-F]{24})/);
            if (!id) return [];
            return getJson(baseOf(link) + "/api/file/get/" + id[1], filepressHeaders(baseOf(link), id[1])).then(function (json) {
                return json && typeof json === "object" && "status" in json ? extractFilepress(link, id[1], json) : [];
            });
        });
    }

    function postBaseName(content, raw) {
        var h2 = content.match(/<h2[^>]*class="[^"]*\bname\b[^"]*"[^>]*>([\s\S]*?)<\/h2>/i);
        var name = h2 && textOf(h2[1]);
        if (!name) {
            name = raw.replace(/\s*[-\u2013]?\s*Download\s*&?\s*Watch\s*Online.*$/i, "");
            var cut = name.search(/ \u2013 | WEB-DL| WEB-Rip| BluRay| HDRip| HDTV| Dual Audio/i);
            if (cut > 0) name = name.slice(0, cut);
        }
        return name
            .replace(/\[[^\]]*\]|\(\s*\d{4}(?:\s*-\s*\d{4})?\s*\)/g, " ")
            .replace(/\bS\d{1,2}\s*E\d{1,4}(?:-\d{1,4})?\b|\bS\d{1,2}\b|Season[- ]?\d+|Epi[- ]?\d+(?:-\d+)?|Part[- ]?\d+/gi, " ");
    }

    function collectLinks(content, raw, seasonNumber, episodeNumber) {
        var heads = [];
        var pattern = /<([a-z0-9]+)\b[^>]*class="[^"]*\bpost-section-title\b[^"]*"[^>]*>([\s\S]*?)<\/\1>/gi;
        var match;
        while ((match = pattern.exec(content)) !== null) {
            heads.push({ header: textOf(match[2]), start: match.index, end: match.index + match[0].length });
        }
        var sections = heads.map(function (head, i) {
            var segment = content.slice(head.end, i + 1 < heads.length ? heads[i + 1].start : content.length);
            return {
                header: head.header,
                links: anchors(segment).filter(function (a) { return /^https?:\/\//i.test(a.href); }).map(function (a) {
                    return { href: a.href, text: a.text, size: (a.text.match(/[\d.]+\s*(?:gb|mb)/i) || [""])[0] };
                })
            };
        });
        var isSeries = sections.some(function (s) { return /(?:Epi|Part)[- ]?\d+/i.test(s.header); });
        if (!isTv) {
            return isSeries ? [] : [].concat.apply([], sections.map(function (s) { return s.links; }));
        }
        var sm = raw.match(/Season[- ]?(\d+)/i) || raw.match(/\bS(\d{1,2})\s*E/i) || raw.match(/\bS(\d{1,2})\b/i);
        if (!isSeries || (sm ? parseInt(sm[1], 10) : 1) !== seasonNumber) return [];
        var out = [];
        sections.forEach(function (s) {
            var ep = s.header.match(/Epi[- ]?(\d+)(?:-(\d+))?/i);
            var part = s.header.match(/Part[- ]?(\d+)/i);
            var included = ep
                ? episodeNumber >= parseInt(ep[1], 10) && episodeNumber <= parseInt(ep[2] || ep[1], 10)
                : part && parseInt(part[1], 10) === episodeNumber;
            if (included) out = out.concat(s.links);
        });
        return out;
    }

    function enrichMetadata(src, quality, server, size, bytes, minutes) {
        var dot = " \u2022 ";
        function has(re) {
            return re.test(src);
        }
        function pair(x, y) {
            return new RegExp(x + ".*" + y + "|" + y + ".*" + x, "i");
        }
        var ddp = "ddp.?5[.\\s]?1";
        var seven = "7[.\\s]?1";
        var audioTable = [
            [pair(ddp, "truehd.*" + seven), "DDP 5.1 + TrueHD 7.1"],
            [pair(ddp, "ddp.?" + seven), "DDP 5.1 + DDP 7.1"],
            [pair(ddp, "aac.?" + seven), "DDP 5.1 + AAC 7.1"],
            [new RegExp(ddp, "i"), "DDP 5.1"],
            [/truehd/i, "TrueHD 7.1"],
            [pair("aac", seven), "AAC 7.1"],
            [/aac/i, "AAC 5.1"]
        ];
        var languages = [
            [/\b(?:english|eng)\b/i, "English"], [/\bhindi\b/i, "Hindi"], [/\btamil\b/i, "Tamil"],
            [/\btelugu\b/i, "Telugu"], [/\bmalayalam\b/i, "Malayalam"], [/\bkannada\b/i, "Kannada"],
            [/\b(?:bengali|bangla)\b/i, "Bengali"], [/\bpunjabi\b/i, "Punjabi"], [/\bmarathi\b/i, "Marathi"]
        ].filter(function (l) { return has(l[0]); }).map(function (l) { return l[1]; });
        var remux = has(/\bremux\b/i);
        var source = remux || has(/\bblu[-\s]?ray\b/i) ? "Blu-ray" : has(/\b(?:webrip|hdrip)\b/i) ? "WEB-Rip" : "WEB-DL";
        var hdr = has(/\b(?:hdr10\+|hdr10p)\b/i) ? "HDR10+" : has(/\bhdr10\b/i) ? "HDR10" : has(/\bhdr\b/i) ? "HDR" : has(/\bsdr\b/i) ? "SDR" : "";
        var audio = (audioTable.filter(function (a) { return has(a[0]); })[0] || [])[1] || "";
        if (has(/\batmos\b/i)) audio = audio ? audio + " Atmos" : "Atmos";
        var bitrate = bytes && minutes ? ((bytes * 8) / (minutes * 60) / 1000000).toFixed(1) + " Mbps" : "";
        return {
            title: ["MlsBd", quality, size].filter(Boolean).join(dot),
            quality: [
                languages.length ? [quality.toUpperCase()].concat(languages).join(dot) : "",
                [source, remux && "REMUX", has(/\bimax\b/i) && "IMAX", server, bitrate].filter(Boolean).join(dot),
                [has(/\b10[\s-]?bit\b/i) ? "10Bit" : "", has(/\b(?:dv|dolby[\s-]?vision)\b/i) ? "DV" : "", hdr, has(/\b(?:hevc|x265|h\.?265)\b/i) ? "H.265" : "H.264", audio, size].filter(Boolean).join(dot)
            ].filter(Boolean).join("\n")
        };
    }

    function toStreams(sources, minutes) {
        var seen = {};
        var rank = { "2160p": 3, "1080p": 2, "720p": 1 };
        var kept = [];
        sources.forEach(function (s) {
            if (!s.url || seen[s.url]) return;
            var quality = qualityFrom(s.fileName) || qualityFrom(s.quality);
            if (!quality) return;
            seen[s.url] = true;
            var size = (String(s.size || "").match(/[\d.]+\s*(?:gb|mb|kb)/i) || [""])[0];
            var unit = (size.match(/[a-z]+/i) || [""])[0].toLowerCase();
            var bytes = Math.round(parseFloat(size) * ({ gb: 1073741824, mb: 1048576, kb: 1024 })[unit]) || 0;
            kept.push({ index: kept.length, s: s, quality: quality, bytes: bytes, meta: enrichMetadata(((s.fileName || "") + " " + quality).toLowerCase(), quality, s.server || "", size, bytes, minutes) });
        });
        kept.sort(function (a, b) {
            return (rank[b.quality] - rank[a.quality]) || (b.bytes - a.bytes) || (a.index - b.index);
        });
        return kept.map(function (k, position) {
            var tag = IS_TV && isTv ? "" : ("0000000000000000000" + position.toString(2)).slice(-20).replace(/1/g, "\uFEFF").replace(/0/g, "\u200B");
            return { name: tag + k.meta.title, title: tag + k.meta.title, url: k.s.url, quality: k.meta.quality, type: "mkv", headers: hdr(k.s.headers) };
        });
    }

    var seasonNumber = parseInt(season, 10);
    var episodeNumber = parseInt(episode, 10);
    if (!/^\d+$/.test(String(tmdbId)) || (!isTv && mediaType !== "movie") || (isTv && (isNaN(seasonNumber) || isNaN(episodeNumber)))) {
        return Promise.resolve([]);
    }

    return getJson(TMDB_API + "/" + (isTv ? "tv" : "movie") + "/" + tmdbId + "?api_key=" + TMDB_KEY).then(function (details) {
        var title = details && (details.title || details.name);
        if (!title) return [];
        var minutes = isTv
            ? ((details.episode_run_time && details.episode_run_time[0]) || (details.last_episode_to_air && details.last_episode_to_air.runtime) || null)
            : (details.runtime || null);
        var tmdbYear = parseInt((details.release_date || details.first_air_date || "").slice(0, 4), 10) || null;

        return getJson(BASE_URL + "/wp-json/wp/v2/posts?search=" + encodeURIComponent(title) + "&per_page=20&_fields=id,slug,title,link,content,date").then(function (posts) {
            if (!Array.isArray(posts)) return [];
            var links = [];
            var seen = {};
            posts.map(function (post) {
                return { raw: textOf((post.title && post.title.rendered) || ""), content: (post.content && post.content.rendered) || "" };
            }).filter(function (p) {
                if (!p.raw || normalizeTitle(postBaseName(p.content, p.raw)) !== normalizeTitle(title)) return false;
                var year = (p.raw.match(/\(\s*((?:19|20)\d{2})/) || [])[1];
                return isTv || !year || !tmdbYear || Math.abs(parseInt(year, 10) - tmdbYear) <= 1;
            }).slice(0, 4).forEach(function (p) {
                collectLinks(p.content, p.raw, seasonNumber, episodeNumber).forEach(function (link) {
                    if (seen[link.href] || /\b(?:480|360|240)p\b/i.test(link.text)) return;
                    seen[link.href] = true;
                    links.push(link);
                });
            });

            return each(links, function (link) {
                return routeLink(link.href).then(function (items) {
                    return [].concat(items || []).map(function (entry) {
                        entry.quality = entry.quality || link.text;
                        entry.size = entry.size || link.size;
                        return entry;
                    });
                });
            }).then(function (all) {
                return toStreams(all, minutes);
            });
        });
    }).then(null, function () {
        return [];
    });
}

module.exports = { getStreams: getStreams };