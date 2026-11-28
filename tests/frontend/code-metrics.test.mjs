import { test } from 'node:test';
import assert from 'node:assert/strict';
import { createRequire } from 'node:module';
const ts = createRequire(new URL('../../frontend/package.json', import.meta.url))('typescript');
import { stronglyConnected, complexity, functionIdentities } from '../../frontend/scripts/code-metrics.mjs';

test('cycles distinguish connected chains from strongly connected components', () => {
  const graph = new Map([['a', new Set(['b'])], ['b', new Set(['a', 'c'])], ['c', new Set(['d'])], ['d', new Set()]]);
  assert.deepEqual(stronglyConnected(graph).filter(g => g.length > 1), [['a', 'b']]);
});
test('function identities survive line shifts and distinguish callbacks on the same line', () => {
  const read = text => [...functionIdentities(ts.createSourceFile('x.ts',text,ts.ScriptTarget.Latest,true)).values()];
  const text='function f(){ x.map(()=>1); x.map(()=>2); }';
  assert.deepEqual(read(text),read('\n\n'+text));
  assert.equal(new Set(read(text)).size,3);
});
test('complexity ignores strings and nested function bodies', () => {
  const file = ts.createSourceFile('x.ts', 'function f(x) { const s="if (a && b)"; const g=()=>{if(x)return 1;}; if(x && s) return 2; }', ts.ScriptTarget.Latest, true);
  assert.deepEqual(complexity(file.statements[0]), { count: 3, maxNesting: 1 });
});
