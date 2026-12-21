import { createServer } from 'node:http';

const port = Number(process.env.USTAMI_FIXTURE_PORT ?? 8098);
createServer((request, response) => {
  request.resume();
  if (request.method !== 'POST' || request.url !== '/review') {
    response.writeHead(404).end();
    return;
  }
  response.setHeader('content-type', 'application/json');
  response.end(JSON.stringify({
    choices: [{message: {content: JSON.stringify({feedback: 'Проверь порядок слов после weil.', skill: 'verb_order'})}}],
    usage: {prompt_tokens: 19, completion_tokens: 11},
  }));
}).listen(port, '127.0.0.1');
