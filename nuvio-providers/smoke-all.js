// Live checks depend on upstream sites and title availability.
process.env.RENDER = 'true';
const { providers } = require('./config');
const { resolve } = require('./resolver');
const { setContextResolvers } = require('./metadata');
try {
  const tmdb = require('../providers/tmdbCatalog');
  setContextResolvers(tmdb.getStreamContext, tmdb.getContextForImdb);
} catch {
  // Standalone installations can use the configured metadata endpoint.
}
const { parseIdentity } = require('./identity');
const identity = parseIdentity('movie', process.env.TEST_ID || '122');
let next = 0;
const results = [];
async function worker() {
  while (next < providers.length) {
    const [id] = providers[next++];
    let timer;
    try {
      const streams = await Promise.race([
        resolve(id, identity),
        new Promise((_, reject) => { timer = setTimeout(() => reject(Error('timeout')), 25000); })
      ]);
      results.push({ id, links: streams.length });
    } catch (error) { results.push({ id, error: error.message }); }
    finally { clearTimeout(timer); }
    console.log(JSON.stringify(results[results.length - 1]));
  }
}
Promise.all(Array.from({ length: 3 }, worker)).then(() => {
  console.log('SUMMARY', JSON.stringify({
    tested: results.length, withLinks: results.filter(r => r.links > 0).length,
    empty: results.filter(r => r.links === 0).length, errors: results.filter(r => r.error).length
  }));
  process.exit(0);
});
