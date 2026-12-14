import assert from 'node:assert/strict';
import {readdirSync, readFileSync} from 'node:fs';
import {dirname, extname, resolve} from 'node:path';
import {fileURLToPath} from 'node:url';

const here=dirname(fileURLToPath(import.meta.url));
const root=resolve(here,'../..');
const workflowDir=resolve(root,'.github/workflows');
const requiredWorkflows=Object.freeze([
  'android.yml',
  'native-boundary.yml',
  'real-apk.yml',
  'release.yml',
  'legacy-web-compatibility.yml',
]);
const workflowFiles=readdirSync(workflowDir)
  .filter(file=>['.yml','.yaml'].includes(extname(file)))
  .sort();

for(const required of requiredWorkflows){
  assert.ok(workflowFiles.includes(required),`required workflow is missing: ${required}`);
}

let checkoutCount=0;
for(const file of workflowFiles){
  assert.doesNotMatch(file,/-once\.ya?ml$/i,`${file} is a retired one-off workflow and should not remain in .github/workflows`);
  const path=resolve(workflowDir,file);
  const source=readFileSync(path,'utf8');

  assert.doesNotMatch(source,/actions\/checkout@v(?:1|2|3)\b/,
    `${file} uses a deprecated checkout major older than v4`);
  assert.doesNotMatch(source,/node-version:\s*['"]?20(?:\.x)?['"]?\s*$/m,
    `${file} explicitly selects deprecated Node 20`);

  const matches=source.match(/uses:\s*actions\/checkout@v\d+/g)||[];
  checkoutCount+=matches.length;
}

assert.ok(checkoutCount>=requiredWorkflows.length,
  `expected checkout coverage across active workflows, found ${checkoutCount}`);

console.log(`✅ ${workflowFiles.length} native workflows and ${checkoutCount} checkout steps satisfy the runtime contract`);
