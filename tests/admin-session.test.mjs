import test from 'node:test';
import assert from 'node:assert/strict';
import vm from 'node:vm';
import {readFile} from 'node:fs/promises';
const source = await readFile(new URL('../padel-web/src/main/resources/static/js/admin-session.js', import.meta.url), 'utf8');
const tick = () => new Promise(resolve => setImmediate(resolve));
function fixture(initialReplies=[], monitor=true) {
    const calls=[], events={}, actions={}, replies=[...initialReplies];
    const link={href:''};
    const banner={hidden:true,style:{},dataset:{ownerId:'7',monitorEnabled:String(monitor),message:'Session ended'},querySelector:()=>link};
    const response = (authenticated=true,id=7) => new Response(JSON.stringify({authenticated,userType:'OWNER',id}), {status:200});
    const document={hidden:false,readyState:'complete',querySelector:selector=>selector==='[data-admin-session]'?banner:null,addEventListener:(name,fn)=>{events[name]=fn;}};
    const window={fetch:async (input,init={})=>{
        calls.push({url:typeof input==='string'?input:input.url||input.href,method:init.method||input.method||'GET'});
        const next=replies.shift();
        if(next instanceof Error)throw next;
        return next||response();
    },addEventListener:(name,fn)=>{actions[name]=fn;}};
    const context={window,document,navigator:{onLine:true},location:new URL('https://example.test/tournaments/team-playoff/admin/42?lang=ru'),
        URL,Response,Headers,Promise,JSON,Date,Number,String,encodeURIComponent,setInterval:()=>1,setTimeout:()=>2,clearTimeout:()=>{}};
    vm.runInNewContext(source,context);
    return {calls,events,actions,replies,banner,window,link,response,context};
}
test('network loss and server error do not mark a valid session expired',async()=>{
    const f=fixture();await tick();
    f.replies.push(new Error('offline'));await f.actions.online();
    assert.equal(f.banner.hidden,true);
    f.replies.push(new Response('{}',{status:503}));await f.actions.focus();
    assert.equal(f.banner.hidden,true);
    assert.ok(f.calls.every(x=>x.method==='GET'));
});
test('expired request is never replayed after reconnect or renewed login',async()=>{
    const f=fixture();await tick();
    f.replies.push(new Response('{}',{status:401}));
    await f.window.fetch('/api/admin/score',{method:'POST',body:'6:4'});
    assert.equal(f.banner.hidden,false);
    const sent=f.calls.length;
    const blocked=await f.window.fetch('/api/admin/score',{method:'POST',body:'6:4'});
    assert.equal(blocked.status,401);assert.equal(f.calls.length,sent);
    await f.actions.online();await f.actions.focus();
    assert.equal(f.calls.filter(x=>x.method==='POST').length,1);
    assert.equal(f.banner.hidden,true);
    assert.equal(new URL(f.link.href,'https://example.test').searchParams.get('destination'),'/tournaments/team-playoff/admin/42?lang=ru');
});
test('different account cannot reuse old page drafts or submit its form',async()=>{
    const f=fixture();await tick();
    assert.equal(f.window.adminDraftKey('match42'),'padel_owner_7:match42');
    f.replies.push(f.response(true,8));await f.actions.focus();
    assert.equal(f.banner.hidden,false);
    let prevented=false;
    f.events.submit({target:{action:'https://example.test/admin/tournaments/42/payments'},preventDefault(){prevented=true;},stopImmediatePropagation(){}});
    assert.equal(prevented,true);
    assert.ok(f.calls.every(x=>x.method==='GET'));
});
test('uncertain mutation response is not resent automatically',async()=>{
    const f=fixture();await tick();
    f.replies.push(new Error('response lost'));
    await assert.rejects(f.window.fetch(new URL('/api/admin/score','https://example.test'),{method:'POST',body:'6:4'}));
    await f.actions.online();
    assert.equal(f.calls.filter(x=>x.method==='POST').length,1);
    assert.equal(f.banner.hidden,true);
});

test('focus during an in-flight check triggers a fresh check afterwards',async()=>{
    let release;const pending=new Promise(resolve=>{release=resolve;});
    const f=fixture([pending]);
    f.replies.push(f.response(false));
    const ongoing=f.actions.focus();
    release(f.response());await ongoing;await tick();
    assert.equal(f.calls.length,2);assert.equal(f.banner.hidden,false);
});

test('disabled session policy preserves draft scope without adding requests or fetch interception',async()=>{
    const f=fixture([],false);await tick();
    assert.equal(f.calls.length,0);
    assert.equal(f.window.adminDraftKey('match42'),'padel_owner_7:match42');
    f.replies.push(new Response('{}',{status:401}));
    await f.window.fetch('/api/admin/audience');
    assert.equal(f.banner.hidden,true);
    assert.equal(f.calls.length,1);
});

test('successful read after renewed login verifies the owner and unlocks only a new explicit action',async()=>{
    const f=fixture();await tick();
    f.replies.push(new Response('{}',{status:401}));await f.window.fetch('/api/admin/history');
    assert.equal(f.banner.hidden,false);
    f.replies.push(new Response('{}',{status:200}),f.response());
    assert.equal((await f.window.fetch('/api/admin/audience')).status,200);
    assert.equal(f.banner.hidden,true);
    assert.equal(f.calls.filter(x=>x.method==='POST').length,0);
    await f.window.fetch('/api/admin/preview',{method:'POST'});
    assert.equal(f.calls.filter(x=>x.method==='POST').length,1);
    f.replies.push(f.response(true,8));await f.actions.focus();
    f.replies.push(new Response('{}',{status:200}),f.response(true,8));
    await f.window.fetch('/api/admin/audience');
    assert.equal(f.banner.hidden,false);
    assert.equal((await f.window.fetch('/api/admin/preview',{method:'POST'})).status,401);
    assert.equal(f.calls.filter(x=>x.method==='POST').length,1);
});
