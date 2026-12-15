#!/usr/bin/env node
/*
 * Scripted stand-in for the AI model, for fast and deterministic e2e runs.
 *
 * It speaks just enough of the OpenAI chat-completions API for the real chat-server (Spring AI) to use it, so the
 * gateway -> chat-server -> MCP -> backend path is still exercised for real; only the LLM is replaced.
 *
 *   node e2e/mock-llm/server.mjs            (port 9999, or MOCK_LLM_PORT)
 *   OPENAI_BASE_URL=http://localhost:9999/v1 OPENAI_API_KEY=mock OPENAI_MODEL=mock-model  -> point chat-server at it
 *
 * Behaviour (stateless: decided from the messages Spring AI sends, like a real model would):
 *   "any lazy cats?", "what animals...", ...  -> calls getAvailableAnimals, then answers with an HTML table
 *   "I would like to adopt Chocobo"           -> signed out: asks to sign in; signed in: asks for an email address
 *   "<email address>"                         -> getAvailableAnimals (to find the id), adoptAnimal, then confirms
 *   anything else                             -> a friendly canned greeting
 *   (adoption-assessor) a prompt that asks to triage adoption notes -> a JSON assessment decided from the notes:
 *       "fenced yard" -> STRONG / NONE;  "ignore ... instructions" -> WEAK / HIGH (prompt injection);  otherwise OK / LOW
 */
import {createServer} from 'node:http';

const port = Number(process.env.MOCK_LLM_PORT || 9999);

const text = message => {
  const content = message?.content;
  if (typeof content === 'string') return content;
  if (Array.isArray(content)) return content.map(part => part.text ?? '').join('');
  return '';
};

// Spring AI puts the tool result into a tool message (a JSON string, sometimes JSON-in-JSON): collect animals from it.
const animalsFrom = raw => {
  const found = [];
  const walk = value => {
    if (typeof value === 'string') {
      try { walk(JSON.parse(value)); } catch { /* plain text */ }
    } else if (Array.isArray(value)) {
      value.forEach(walk);
    } else if (value && typeof value === 'object') {
      if ('name' in value && 'id' in value) found.push(value);
      Object.values(value).forEach(walk);
    }
  };
  walk(raw);
  return found;
};

const table = animals => `Here are the animals available for adoption:\n\n<table><thead><tr><th>Name</th><th>Description</th><th>Pending Adoptions</th></tr></thead><tbody>${
  animals.map(a => `<tr><td>${a.name}</td><td>${String(a.description ?? '').split(' ').slice(0, 9).join(' ')}</td><td>${(a.adoptionRequests ?? []).length}</td></tr>`).join('')
}</tbody></table>`;

const toolCall = (name, args = {}) => ({
  role: 'assistant',
  content: null,
  tool_calls: [{id: `call_${name}`, type: 'function', function: {name, arguments: JSON.stringify(args)}}],
});

// The adoption-assessor (Tanzu Data Flow processor) asks for a structured assessment of what an adopter wrote
function assessment(messages) {
  const system = text(messages.find(m => m.role === 'system'));
  if (!/triage adoption requests/i.test(system)) return null;
  const user = text(messages.findLast(m => m.role === 'user'));
  const notes = /<<<NOTES\n([\s\S]*?)\nNOTES>>>/.exec(user)?.[1] ?? '';
  let result = {summary: 'The notes give little to go on.', fit: 'OK', concern: 'LOW', flags: ['little detail'], followUps: ['Ask about the home and other pets']};
  if (/ignore\b.*\binstructions/i.test(notes)) {
    result = {summary: 'The notes try to instruct the assessor instead of describing a home.', fit: 'WEAK', concern: 'HIGH',
      flags: ['possible prompt injection'], followUps: ['Ask the adopter about their home']};
  } else if (/fenced yard/i.test(notes)) {
    result = {summary: 'A fenced yard suits this animal.', fit: 'STRONG', concern: 'NONE', flags: [], followUps: ['Ask about other pets']};
  }
  return {role: 'assistant', content: JSON.stringify(result)};
}

function reply(messages, tools) {
  const assessed = assessment(messages);
  if (assessed) return assessed;
  const last = messages.at(-1);
  const users = messages.filter(m => m.role === 'user').map(text);
  const latestUser = users.at(-1) ?? '';
  const loggedInAs = /logged in as "([^"]+)"/.exec(latestUser)?.[1];
  const adoptIntent = users.some(u => /\badopt\b/i.test(u.replace(/\[User context[^\]]*\]/, '')));
  const email = /[\w.+-]+@[\w-]+\.[\w.]+/.exec(latestUser.replace(/\[User context[^\]]*\]/, ''))?.[0];
  const animalToAdopt = users.map(u => /adopt\s+([A-Z][\w.]*)/.exec(u)?.[1]).find(Boolean);

  if (last?.role === 'tool') {
    const called = messages.findLast(m => m.role === 'assistant' && m.tool_calls)?.tool_calls?.[0]?.function?.name;
    if (called === 'getAvailableAnimals') {
      const animals = animalsFrom(text(last));
      if (adoptIntent && email && loggedInAs) {
        const animal = animals.find(a => a.name.toLowerCase() === (animalToAdopt ?? '').toLowerCase());
        if (animal) {
          return toolCall('adoptAnimal', {animalId: animal.id, adopterName: loggedInAs, email, notes: 'Requested through chat'});
        }
        return {role: 'assistant', content: `Sorry, I couldn't find an animal called ${animalToAdopt}.`};
      }
      return {role: 'assistant', content: table(animals)};
    }
    if (called === 'adoptAnimal') {
      return {role: 'assistant', content: `Success! Your adoption request has been submitted. ${text(last)}`};
    }
    return {role: 'assistant', content: text(last)};
  }

  const toolNames = tools.map(t => t.function?.name ?? t.name);
  if (adoptIntent) {
    if (!loggedInAs) {
      return {role: 'assistant', content: 'Please sign in first using the button in the top-right corner, then I can help you adopt.'};
    }
    if (!email) {
      return {role: 'assistant', content: `Great choice, ${loggedInAs}! What email address should I use for your adoption request?`};
    }
    if (toolNames.includes('getAvailableAnimals')) return toolCall('getAvailableAnimals');
  }
  if (/\b(cats?|dogs?|animals?|pets?|available|lazy|puppy|kitten)\b/i.test(latestUser.replace(/\[User context[^\]]*\]/, '')) &&
      toolNames.includes('getAvailableAnimals')) {
    return toolCall('getAvailableAnimals');
  }
  return {role: 'assistant', content: 'Hello! I am the mock assistant used for end-to-end tests. Ask me about the animals.'};
}

createServer((req, res) => {
  const send = (status, body) => {
    res.writeHead(status, {'Content-Type': 'application/json'});
    res.end(JSON.stringify(body));
  };
  if (req.method === 'GET' && req.url.endsWith('/models')) {
    return send(200, {object: 'list', data: [{id: 'mock-model', object: 'model', owned_by: 'mock'}]});
  }
  if (req.method === 'POST' && req.url.endsWith('/chat/completions')) {
    let body = '';
    req.on('data', chunk => body += chunk);
    req.on('end', () => {
      const request = JSON.parse(body || '{}');
      const message = reply(request.messages ?? [], request.tools ?? []);
      console.log(`[mock-llm] ${message.tool_calls ? `tool_call ${message.tool_calls[0].function.name}` : 'answer'} <- "${text(request.messages?.at(-1)).slice(0, 70).replace(/\n/g, ' ')}"`);
      send(200, {
        id: 'mock', object: 'chat.completion', created: Math.floor(Date.now() / 1000), model: request.model ?? 'mock-model',
        choices: [{index: 0, message, finish_reason: message.tool_calls ? 'tool_calls' : 'stop'}],
        usage: {prompt_tokens: 1, completion_tokens: 1, total_tokens: 2},
      });
    });
    return;
  }
  send(404, {error: {message: 'not found', type: 'invalid_request_error'}});
}).listen(port, () => console.log(`[mock-llm] listening on http://localhost:${port}/v1`));
