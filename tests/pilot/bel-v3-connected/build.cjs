'use strict';
const fs=require('node:fs'),path=require('node:path'),{createHash}=require('node:crypto');
const file=x=>path.join(__dirname,x),script=fs.readFileSync(file('ui.js'),'utf8');
const html=fs.readFileSync(file('template.html'),'utf8').replace('__HASH__',createHash('sha256').update(script).digest('base64')).replace('__SCRIPT__',()=>script);
fs.writeFileSync(file('pilot.html'),html);
