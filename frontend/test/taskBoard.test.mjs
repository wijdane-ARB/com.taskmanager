import test from 'node:test';
import assert from 'node:assert/strict';
import {laneForStatus,moveStatus} from '../src/taskBoard.ts';
test('lane changes preserve server status semantics',()=>{
 assert.equal(moveStatus('PENDING','progress'),'IN_PROGRESS');
 assert.equal(moveStatus('IN_PROGRESS','done'),'COMPLETED');
 assert.equal(moveStatus('IN_PROGRESS','todo'),'PENDING');
 assert.equal(moveStatus('COMPLETED','todo'),'REOPENED');
 assert.equal(moveStatus('REOPENED','progress'),'IN_PROGRESS');
});
test('no duplicate, cancelled or forbidden moves',()=>{
 assert.equal(moveStatus('PENDING','todo'),null);
 assert.equal(moveStatus('COMPLETED','progress'),null);
 assert.equal(moveStatus('CANCELLED','todo'),null);
 assert.equal(laneForStatus('REOPENED'),'todo');
});
