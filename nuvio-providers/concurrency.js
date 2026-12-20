async function mapLimit(items, limit, fn) {
  const results = new Array(items.length);
  let index = 0;
  async function worker() {
    while (index < items.length) {
      const current = index++;
      results[current] = await fn(items[current], current);
    }
  }
  await Promise.all(Array.from({ length: Math.min(limit, items.length) }, worker));
  return results;
}
function firstSuccessful(items, limit, fn) {
  return new Promise(resolve => {
    const count = Math.min(limit, items.length);
    let index = 0, active = count, found = false;
    if (!active) return resolve(null);
    async function worker() {
      while (!found && index < items.length) {
        const item = items[index++];
        try {
          const value = await fn(item);
          if (value && !found) { found = true; resolve(value); }
        } catch {}
      }
      if (--active === 0 && !found) resolve(null);
    }
    for (let i = 0; i < count; i++) worker();
  });
}
module.exports = { mapLimit, firstSuccessful };
