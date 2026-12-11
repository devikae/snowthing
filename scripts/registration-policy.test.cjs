const test=require('node:test'),assert=require('node:assert/strict'),fs=require('node:fs'),path=require('node:path');
const directory=path.join(__dirname,'../shared/registration-policies');
const read=(name)=>JSON.parse(fs.readFileSync(path.join(directory,name+'.json'),'utf8'));
test('registration policy manifest selects an immutable published snapshot',()=>{
 const manifest=read('current');
 assert.match(manifest.version,/^[a-z0-9-]+$/);
 const policy=read(manifest.version);
 assert.equal(policy.version,manifest.version);assert(policy.sections.length>=4);assert(policy.collection.items);assert(policy.collection.retention);
 const frontend=fs.readFileSync(path.join(__dirname,'../frontend/app/lib/registrationPolicy.ts'),'utf8');
 assert(frontend.includes(manifest.version+'.json'));
 assert(fs.readFileSync(path.join(__dirname,'../backend/build.gradle'),'utf8').includes("from('../shared/registration-policies')"));
});
test('terms manifest selects a snapshot the frontend can open',()=>{
 const manifest=read('current');
 assert.match(manifest.termsVersion,/^[a-z0-9-]+$/);
 const terms=read(manifest.termsVersion);
 assert.equal(terms.version,manifest.termsVersion);assert(terms.sections.length>=4);
 assert(fs.readFileSync(path.join(__dirname,'../frontend/app/lib/registrationPolicy.ts'),'utf8').includes(manifest.termsVersion+'.json'));
});
test('a document with unresolved operator facts stays a draft',()=>{
 for(const file of fs.readdirSync(directory).filter(name=>name!=='current.json')){
  const text=fs.readFileSync(path.join(directory,file),'utf8');
  if(text.includes('[확정 필요'))assert.equal(JSON.parse(text).draft,true,file);
 }
});
test('current documents say under-14s cannot join and offer no guardian path',()=>{
 const manifest=read('current');
 for(const name of [manifest.version,manifest.termsVersion]){
  const text=fs.readFileSync(path.join(directory,name+'.json'),'utf8');
  assert(text.includes('만 14세 미만은 가입할 수 없습니다'),name);
  assert(!text.includes('법정대리인'),name);
 }
});
test('upcoming documents are published snapshots the frontend registers',()=>{
 const manifest=read('current');
 const frontend=fs.readFileSync(path.join(__dirname,'../frontend/app/lib/registrationPolicy.ts'),'utf8');
 for(const name of [manifest.upcomingVersion,manifest.upcomingTermsVersion].filter(Boolean)){
  assert.match(name,/^[a-z0-9-]+$/);
  const doc=read(name);
  assert.equal(doc.version,name);assert.equal(doc.draft,false,name);
  const lines=frontend.split(/\r?\n/);
  const imported=lines.map(line=>line.match(/^import (\w+) from "[^"]*\/([a-z0-9-]+)\.json";$/)).find(match=>match&&match[2]===name);
  assert(imported,name+' import');
  assert(lines.some(line=>line.trim()==='['+imported[1]+'.version]: '+imported[1]+','),name+' registry entry');
  const text=fs.readFileSync(path.join(directory,name+'.json'),'utf8');
  assert(text.includes('만 14세 미만은 가입할 수 없습니다'),name);
  assert(!text.includes('법정대리인'),name);
 }
});
