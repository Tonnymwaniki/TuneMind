// TuneMind HTTP server and Voice relay.
import './bootstrap';

import http from 'http';
import os from 'os';
import app from './app';
import { createPyAiOmniUpgrade } from './api/v1/pyaiOmniRelay';
import { isAiOpenAccess } from './config/premiumLaunch';

const PORT = process.env.PORT ? parseInt(process.env.PORT, 10) : 3000;
const HOST = isAiOpenAccess() ? '127.0.0.1' : '0.0.0.0';

const server = http.createServer(app);

const upgradePyAiOmni = createPyAiOmniUpgrade();
server.on('upgrade', (request, socket, head) => {
  if (request.url === '/ws/pyai-omni') void upgradePyAiOmni(request, socket, head);
  else socket.destroy();
});

server.listen(PORT, HOST, () => {
  console.log(`TuneMind backend listening on ${HOST}:${PORT}`);
  if (HOST === '127.0.0.1') return;

  const interfaces = os.networkInterfaces();
  const lanUrls: string[] = [];
  for (const name of Object.keys(interfaces)) {
    for (const net of interfaces[name] || []) {
      if (net.family === 'IPv4' && !net.internal) {
        lanUrls.push(`http://${net.address}:${PORT}`);
      }
    }
  }

  console.log('===================================================================');
  if (lanUrls.length > 0) {
    console.log('📡 WIRELESS MODE (Same Wi-Fi / Hotspot — NO USB CABLE NEEDED):');
    console.log('   Tap the top card in the TuneMind phone app and enter:');
    for (const url of lanUrls) {
      console.log(`   👉 ${url}`);
    }
  }
  console.log('🌍 GLOBAL ONLINE MODE (Works on 4G/5G anywhere without Wi-Fi):');
  console.log('   Run in a 2nd terminal: npm run tunnel');
  console.log('   Then paste the https://xxxx.loca.lt URL into the phone app!');
  console.log('===================================================================');
});

export default app;
