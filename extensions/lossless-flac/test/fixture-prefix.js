// The real host converts the bounded prefix to UTF-8; even binary data may be lossy.
const fs = require('node:fs');
const path = require('node:path');
module.exports = fs.readFileSync(path.join(__dirname, '../../../base/app/src/androidTest/assets/tone16.flac'))
  .subarray(0, 42).toString('utf8');
