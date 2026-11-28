import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';
const ROOT = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '../..');
import { chromium } from '@playwright/test';

export default async function () {
  if (process.env.METRICS_COLLECT !== '1') return;
  const out = path.resolve(ROOT, '.metrics');
  const dir = path.join(out, 'browser-samples');
  if (!fs.existsSync(dir)) return;
  const samples = fs.readdirSync(dir).filter(f => f.endsWith('.json')).map(f => JSON.parse(fs.readFileSync(path.join(dir, f), 'utf8')));
  const measurements = [];
  const add = (component, entity, metric, value, unit) => measurements.push({ component, entity, metric, value, unit });
  const merged = new Map();
  let missingMaps=0;
  for (const sample of samples) {
    missingMaps += sample.missingMaps;
    for (const [file, coverage] of Object.entries(sample.coverage)) {
      if (!/\/(client-web|bank-web|shared)\/src\//.test(file) || file.includes('/node_modules/')) continue;
      if (!merged.has(file)) merged.set(file, structuredClone(coverage));
      else {
        const old=merged.get(file);
        for(const key of Object.keys(coverage.s)) old.s[key]=Math.max(old.s[key]||0,coverage.s[key]);
        for(const key of Object.keys(coverage.b)) old.b[key]=coverage.b[key].map((n,i)=>Math.max(old.b[key]?.[i]||0,n));
      }
    }
  }
  for(const app of ['client-web','bank-web']) {
    const group=samples.filter(s=>s.app===app && s.scenario==='login-sample');
    add(app,'browser','samples',group.length,'samples');
    add(app,'browser','errors',group.reduce((n,s)=>n+s.errors,0),'errors');
    for(const metric of ['LCP','INP','CLS']) {
      const values=group.map(s=>s.vitals[metric]).filter(Number.isFinite).sort((a,b)=>a-b);
      add(app,metric,'samples',values.length,'samples');
      for(const q of [0.5,0.75,0.95]) if(values.length) {
        const index=(values.length-1)*q, a=Math.floor(index), b=Math.ceil(index);
        add(app,metric,`p${q*100}`,values[a]+(values[b]-values[a])*(index-a),metric==='CLS'?'ratio':'ms');
      }
    }
  }
  for(const component of ['client-web','bank-web','shared']) {
    let lines=0,hitLines=0,branches=0,hitBranches=0;
    for(const [file,c] of merged) if(file.includes(`/${component}/src/`)) {
      const lineHits=new Map();
      for(const [key,loc] of Object.entries(c.statementMap)) for(let line=loc.start.line;line<=loc.end.line;line++) {
        lineHits.set(line,Math.max(lineHits.get(line)||0,c.s[key]));
      }
      lines+=lineHits.size;hitLines+=[...lineHits.values()].filter(n=>n>0).length;
      for(const counts of Object.values(c.b)) { branches+=counts.length;hitBranches+=counts.filter(n=>n>0).length; }
    }
    if(lines) add(component,'browser-journey','coverage.line',100*hitLines/lines,'percent');
    if(branches) add(component,'browser-journey','coverage.branch',100*hitBranches/branches,'percent');
  }
  const browser=await chromium.launch({channel:process.env.PLAYWRIGHT_CHANNEL ?? 'chrome'});
  const browserVersion=browser.version();await browser.close();
  fs.writeFileSync(path.join(out,'browser-results.json'),JSON.stringify({measurements,browser:browserVersion,details:{missingMaps,files:merged.size,samples:samples.length}},null,2));
}
