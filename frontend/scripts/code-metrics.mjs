import ts from 'typescript';
import fs from 'node:fs';
import path from 'node:path';

const root = path.resolve(import.meta.dirname, '..');
const measurements = [], edges = [], cycles = [], violations = [], locations = {};
const add = (component, entity, metric, value, unit) => measurements.push({ component, entity, metric, value, unit });
const own = file => /\/(client-web|bank-web|shared)\/src\//.test(file) && !file.endsWith('.d.ts');
const id = file => path.relative(root, file).replaceAll(path.sep, '/');

export function stronglyConnected(graph) {
  const index = new Map(), low = new Map(), active = new Set(), stack = [], groups = [];
  let next = 0;
  function visit(v) {
    index.set(v, next); low.set(v, next++); stack.push(v); active.add(v);
    for (const w of graph.get(v) ?? []) {
      if (!index.has(w)) { visit(w); low.set(v, Math.min(low.get(v), low.get(w))); }
      else if (active.has(w)) low.set(v, Math.min(low.get(v), index.get(w)));
    }
    if (low.get(v) === index.get(v)) {
      const group = []; let w;
      do { w = stack.pop(); active.delete(w); group.push(w); } while (w !== v);
      groups.push(group.sort());
    }
  }
  for (const v of graph.keys()) if (!index.has(v)) visit(v);
  return groups;
}

export function complexity(node) {
  let count = 1, maxNesting = 0;
  function visit(n, depth) {
    if (n !== node && ts.isFunctionLike(n)) return;
    const control = ts.isIfStatement(n) || ts.isForStatement(n) || ts.isForInStatement(n) || ts.isForOfStatement(n)
      || ts.isWhileStatement(n) || ts.isDoStatement(n) || ts.isCatchClause(n) || ts.isConditionalExpression(n);
    const logical = ts.isBinaryExpression(n) && [ts.SyntaxKind.AmpersandAmpersandToken, ts.SyntaxKind.BarBarToken,
      ts.SyntaxKind.QuestionQuestionToken].includes(n.operatorToken.kind);
    if (control || logical || ts.isCaseClause(n)) count++;
    const nextDepth = depth + (control ? 1 : 0); maxNesting = Math.max(maxNesting, nextDepth);
    ts.forEachChild(n, child => visit(child, nextDepth));
  }
  visit(node, 0); return { count, maxNesting };
}

/** Named functions survive line shifts; anonymous callbacks are scoped to their owner. */
export function functionIdentities(source) {
  const result = new Map(), counts = new Map();
  function walk(node, owner = '') {
    let nextOwner = owner;
    if (ts.isFunctionLike(node) && node.body) {
      let label = node.name?.getText(source);
      if (!label && ts.isVariableDeclaration(node.parent)) label = node.parent.name.getText(source);
      if (!label && ts.isPropertyAssignment(node.parent)) label = node.parent.name.getText(source);
      if (!label && ts.isCallExpression(node.parent)) {
        const expression=node.parent.expression;
        const called=ts.isPropertyAccessExpression(expression) ? expression.name.text : ts.isIdentifier(expression) ? expression.text : '<call>';
        label = `${called}:arg${node.parent.arguments.indexOf(node)}`;
      }
      if (!label && ts.isJsxExpression(node.parent) && ts.isJsxAttribute(node.parent.parent)) label = node.parent.parent.name.getText(source);
      label ??= '<anonymous>';
      const key = `${owner}/${label}`;
      const count = counts.get(key) ?? 0; counts.set(key, count+1);
      nextOwner = `${key}[${count}]`;
      result.set(node,nextOwner);
    }
    ts.forEachChild(node,child=>walk(child,nextOwner));
  }
  walk(source); return result;
}

function analyze() {
  const files = new Map();
  for (const app of ['client-web', 'bank-web', 'shared']) {
    const configFile = ts.readConfigFile(path.join(root, app, 'tsconfig.json'), ts.sys.readFile);
    const config = ts.parseJsonConfigFileContent(configFile.config, ts.sys, path.join(root, app));
    const program = ts.createProgram(config.fileNames, config.options);
    const checker = program.getTypeChecker();
    for (const source of program.getSourceFiles().filter(s => own(s.fileName))) {
      const file = id(source.fileName);
      if (files.has(file)) continue;
      const imports = new Set(); files.set(file, imports);
      const component = file.split('/')[0];
      const identities = functionIdentities(source);
      function walk(node) {
        if ((ts.isImportDeclaration(node) || ts.isExportDeclaration(node)) && node.moduleSpecifier) {
          const symbol = checker.getSymbolAtLocation(node.moduleSpecifier);
          const target = symbol?.declarations?.find(ts.isSourceFile);
          if (target && own(target.fileName)) imports.add(id(target.fileName));
        }
        if (ts.isFunctionLike(node) && node.body) {
          const position = source.getLineAndCharacterOfPosition(node.getStart());
          const entity = `${file}#${identities.get(node)}`;
          locations[entity] = { file, line: position.line+1, column: position.character+1 };
          const c = complexity(node);
          add(component, entity, 'complexity', c.count, 'paths');
          add(component, entity, 'nesting', c.maxNesting, 'levels');
        }
        ts.forEachChild(node, walk);
      }
      walk(source);
      const dist = path.join(root, component, 'dist');
      if (fs.existsSync(dist) && !measurements.some(m => m.component === component && m.metric === 'bundle.js.bytes')) {
        let bytes = 0;
        function scan(dir) { for (const item of fs.readdirSync(dir, { withFileTypes: true })) {
          const p = path.join(dir, item.name);
          if (item.isDirectory()) scan(p); else if (p.endsWith('.js')) bytes += fs.statSync(p).size;
        } }
        scan(dist); add(component, 'build', 'bundle.js.bytes', bytes, 'bytes');
      }
    }
  }
  for (const targets of [...files.values()]) for (const target of targets) if (!files.has(target)) files.set(target, new Set());
  for (const [file, targets] of files) {
    const ca = [...files.values()].filter(set => set.has(file)).length, ce = targets.size;
    const component = file.split('/')[0];
    add(component, file, 'ca', ca, 'modules'); add(component, file, 'ce', ce, 'modules');
    if (ca + ce > 0) add(component, file, 'instability', ce / (ca + ce), 'ratio');
    for (const target of targets) {
      edges.push({ from: file, to: target });
      if ((component === 'shared' && !target.startsWith('shared/')) ||
          (component !== 'shared' && !target.startsWith(`${component}/`) && !target.startsWith('shared/'))) {
        violations.push({ from: file, to: target, rule: 'frontend-boundaries' });
      }
    }
  }
  cycles.push(...stronglyConnected(files).filter(g => g.length > 1));
  add('frontend', 'project', 'cycles', cycles.length, 'cycles');
  add('frontend', 'project', 'architecture.violations', violations.length, 'violations');
  add('frontend', 'project', 'modules', files.size, 'modules');
  fs.mkdirSync(path.join(root, '../.metrics'), { recursive: true });
  fs.writeFileSync(path.join(root, '../.metrics/frontend-code.json'), JSON.stringify({ measurements, details: { edges, cycles, violations, locations } }, null, 2));
}

if (process.argv[1] === import.meta.filename) analyze();
