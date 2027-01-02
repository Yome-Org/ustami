import { createServer } from 'node:http';

const port = Number(process.env.USTAMI_FIXTURE_PORT ?? 8098);
createServer(async (request, response) => {
  const counting = request.url === '/v1/responses/input_tokens';
  if (request.method !== 'POST' || (!counting && request.url !== '/v1/responses')) {
    request.resume();
    response.writeHead(404).end();
    return;
  }
  let transcription = false;
  let letter;
  try {
    let raw = '';
    for await (const chunk of request) raw += chunk;
    const body = JSON.parse(raw);
    const format = body.text?.format;
    transcription = format?.name === 'writing_ocr';
    const validInput = transcription
      ? body.input?.[0]?.content?.some(item => item.type === 'input_image' && item.image_url.startsWith('data:image/jpeg;base64,'))
      : format?.name === 'writing_feedback' && (letter = JSON.parse(body.input)).letter && letter.points.length;
    if (letter) Object.assign(letter, {focus: Boolean(format.schema.properties.focus), criteria: Object.keys(format.schema.properties.grades.properties)});
    if (request.headers.authorization !== `Bearer ${process.env.OPENAI_API_KEY}` || body.model !== 'gpt-6-luna'
      || (counting ? 'store' in body || 'max_output_tokens' in body : body.store !== false)
      || format?.type !== 'json_schema' || format?.strict !== true || !validInput) {
      response.writeHead(400).end();
      return;
    }
  } catch {
    response.writeHead(400).end();
    return;
  }
  response.setHeader('content-type', 'application/json');
  if (counting) return response.end(JSON.stringify({input_tokens: 19}));
  response.end(JSON.stringify({
    status: 'completed',
    output: [
      {type: 'reasoning', summary: []},
      {type: 'message', role: 'assistant', content: [{type: 'output_text', text: JSON.stringify(transcription
        ? {text: 'Liebe Nora, ich helfe dir am Nachmittag.'}
        : {
          summary: 'The letter is clear. Check the word order after weil.',
          points: letter.points.map(() => ({covered: true, quote: null})),
          errors: [{quote: 'weil ich muss arbeiten', correction: 'weil ich arbeiten muss', skill: 'verb_order', explanation: 'After weil the verb goes last.'}],
          ...(letter.focus ? {focus: {status: 'repeated', quote: 'weil ich muss arbeiten', comment: 'After weil the verb is again not at the end.'}} : {}),
          topic: {reason: 'It answers the task.', status: 'met'},
          greeting: null,
          closing: null,
          grades: Object.fromEntries(letter.criteria.map(id => [id, {reason: 'Mostly clear.', quote: null, grade: 'B'}])),
        })}]},
    ],
    usage: {input_tokens: 19, output_tokens: 11},
  }));
}).listen(port, '127.0.0.1');
