import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import assert from 'node:assert/strict';
import { spawnSync } from 'node:child_process';
import { pathToFileURL } from 'node:url';

const { projectPolicy, GREP_GLOB } = await import(pathToFileURL(process.argv[2]).href);
const parent = fs.mkdtempSync(path.join(os.tmpdir(), 'ide-agent-policy-'));
try {
  const root = path.join(parent,'project'); fs.mkdirSync(root);
  const checked = projectPolicy(root);
  assert.equal(checked('src/new.txt'),path.join(root,'src/new.txt'));
  assert.equal(checked('.'),root);
  assert.throws(()=>checked('../outside.txt'));
  assert.throws(()=>checked(path.join(parent,'outside.txt')));
  fs.symlinkSync(parent,path.join(root,'outside'));
  assert.throws(()=>checked('outside/new.txt'));
  fs.symlinkSync(path.join(parent,'missing'),path.join(root,'dangling'));
  assert.throws(()=>checked('dangling'));
  for (const name of ['.git/config','.env','.env.local','.npmrc','.netrc','.pypirc','release.jks','tls.pem','signing.key'])
    assert.throws(()=>checked(name));
  fs.writeFileSync(path.join(root,'.env'),'SENSITIVE_MATCH');
  fs.symlinkSync(path.join(root,'.env'),path.join(root,'alias.txt'));
  assert.throws(()=>checked('alias.txt'));
  fs.mkdirSync(path.join(root,'.git'));fs.writeFileSync(path.join(root,'.git','config'),'SENSITIVE_MATCH');
  fs.writeFileSync(path.join(root,'main.c'),'VISIBLE_MATCH');
  const result=spawnSync('rg',['--hidden','--glob',GREP_GLOB,'MATCH',root],{encoding:'utf8'});
  assert.equal(result.status,0);assert.match(result.stdout,/VISIBLE_MATCH/);assert.doesNotMatch(result.stdout,/SENSITIVE_MATCH/);
  console.log('POLICY_OK: new paths, traversal, absolute escape, symlinks, dangling symlink, credentials and recursive grep');
} finally { fs.rmSync(parent,{recursive:true,force:true}); }
