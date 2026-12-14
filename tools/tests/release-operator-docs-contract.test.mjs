#!/usr/bin/env node

import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { dirname, resolve } from 'node:path';
import { fileURLToPath } from 'node:url';

const here = dirname(fileURLToPath(import.meta.url));
const root = resolve(here, '../..');
const read = path => readFileSync(resolve(root, path), 'utf8');

const checklist = read('RELEASE_CHECKLIST.md');
const releasing = read('RELEASING.md');
const workflow = read('.github/workflows/release.yml');

for (const [path, content] of [
  ['RELEASE_CHECKLIST.md', checklist],
  ['RELEASING.md', releasing],
  ['.github/workflows/release.yml', workflow],
]) {
  assert.doesNotMatch(content, /\b0\.2\.0\b/, `${path} must not hard-code obsolete 0.2.0 release instructions`);
}

for (const gate of [
  'native Glass Horizon boundary check',
  'release Kotlin compile and native tests',
  'stable non-debuggable QA APK build',
  'android.permission.INTERNET',
]) {
  assert.ok(checklist.includes(gate), `RELEASE_CHECKLIST.md must include native release gate: ${gate}`);
}

assert.ok(releasing.includes('gradle/inkframe-app.properties'), 'RELEASING.md must reference gradle/inkframe-app.properties');
assert.ok(workflow.includes('gradle/inkframe-app.properties'), '.github/workflows/release.yml must read version metadata from gradle/inkframe-app.properties');
assert.match(workflow, /bundleRelease/);

console.log('✅ Native release operator documentation contract passed.');
