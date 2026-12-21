const api = process.env.USTAMI_API ?? 'http://127.0.0.1:8091';
const token = process.env.USTAMI_AGENT_TOKEN;
const format = process.argv[2] ?? 'json';
const metric = process.argv[3];
if (!token || !['json', 'csv', 'catalog', 'query'].includes(format) || (format === 'query' && !metric)) {
  console.error('Set USTAMI_AGENT_TOKEN and run: node tools/analytics.mjs [json|csv|catalog|query METRIC]');
  process.exitCode = 1;
} else {
  try {
    const url = new URL('/internal/analytics/v1/' + (format === 'catalog' || format === 'query' ? format : 'summary'), api);
    const from = process.env.USTAMI_FROM;
    const to = process.env.USTAMI_TO;
    if (from && format !== 'query') url.searchParams.set('from', from);
    if (to && format !== 'query') url.searchParams.set('to', to);
    const response = await fetch(url, {
      method: format === 'query' ? 'POST' : 'GET',
      headers: {authorization: `Bearer ${token}`, 'content-type': 'application/json'},
      body: format === 'query' ? JSON.stringify({metric, from, to}) : undefined,
      signal: AbortSignal.timeout(5000),
    });
    if (!response.ok) throw new Error(`API returned ${response.status}`);
    const summary = await response.json();
    console.log(format !== 'csv' ? JSON.stringify(summary, null, 2)
      : ['metric,value', ...Object.entries(summary).map(([key, value]) => `${key},${value}`)].join('\n'));
  } catch (error) {
    console.error(error.message);
    process.exitCode = 1;
  }
}
