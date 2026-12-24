import test from 'node:test';
import assert from 'node:assert/strict';
import {lanes,laneForStatus,moveStatus,matchesTask,isOverdue} from '../src/taskBoard.ts';
test('four V34 columns map to exact API statuses',()=>{
 assert.deepEqual(lanes.map(l=>l.status),['PENDING','IN_PROGRESS','IN_REVIEW','COMPLETED']);
 for(const l of lanes)assert.equal(laneForStatus(l.status),l.id);
 assert.equal(laneForStatus('REOPENED'),'todo');
 assert.equal(laneForStatus('CANCELLED'),null);
});
test('all distinct column transitions use the target API status',()=>{
 for(const start of [...lanes,{status:'REOPENED',id:'todo'}]){
   for(const end of lanes)assert.equal(moveStatus(start.status,end.id),start.id===end.id?null:end.status);
 }
});
test('cancelled or unknown statuses cannot be moved',()=>{
 for(const l of lanes){assert.equal(moveStatus('CANCELLED',l.id),null);assert.equal(moveStatus('INVALID',l.id),null)}
});
test('search and priority are applied together to authorized task rows',()=>{
 const t={title:'Ship website',description:'Review UI',priorityLevel:'NORMAL',assigneeName:'Demo'};
 assert.equal(matchesTask(t,' review ','NORMAL'),true);
 assert.equal(matchesTask(t,'demo','HIGH'),false);
 assert.equal(matchesTask(t,'not here','all'),false);
});
test('review is overdue when past deadline; completed and cancelled are not',()=>{
 const dueDate='2026-12-20T00:00:00Z', now=Date.parse('2026-12-24T00:00:00Z');
 assert.equal(isOverdue({dueDate,status:'IN_REVIEW'},now),true);
 assert.equal(isOverdue({dueDate,status:'COMPLETED'},now),false);
 assert.equal(isOverdue({dueDate,status:'CANCELLED'},now),false);
});
