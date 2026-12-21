import { createServer } from 'node:http';
import { spawn } from 'node:child_process';

const upstream = createServer((request, response) => {
  const url = new URL(request.url, 'http://localhost');
  const empty = url.searchParams.get('from') === '2030-01-01';
  response.setHeader('content-type', 'application/json');
  response.end(JSON.stringify({
    started: empty ? 0 : 42, submitted: empty ? 0 : 30, viewed: empty ? 0 : 28,
    practiced: empty ? 0 : 19, retested: empty ? 0 : 12, sections: empty ? 0 : 35,
    eligible_7d: empty ? 0 : 38, completed_7d: empty ? 0 : 12,
    feedback_calls: empty ? 0 : 24, feedback_failures: empty ? 0 : 2, feedback_p95_ms: empty ? 0 : 4400,
  }));
});
upstream.listen(18911, '127.0.0.1');
const admin = spawn(process.execPath, ['--import', 'tsx', 'server.ts'], {
  env: {...process.env, NODE_ENV:'production', USTAMI_OWNER_TOKEN:'visual-fixture',
    USTAMI_API:'http://127.0.0.1:18911', ADMIN_PORT:'18912'},
  stdio:'inherit',
});
const stop = () => { admin.kill(); upstream.close(); };
process.on('SIGTERM', stop);
process.on('SIGINT', stop);
admin.on('exit', (code) => { upstream.close(); process.exitCode = code ?? 0; });
