'use strict';
const { app } = require('electron'), path = require('path'); app.setName('Easy PDF');   // stays the old name inside, so settings, passwords and keys are found
if (!app.requestSingleInstanceLock()) app.exit(); else {
const p = require('./update').pick(require('./package.json').version); global.easyVersion = p ? p.v : require('./package.json').version;
require(p ? path.join(p.file, 'main.js') : './main.js');
}
