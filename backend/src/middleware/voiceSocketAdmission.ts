import type { IncomingMessage } from 'http';
import type { Duplex } from 'stream';
import type { WebSocket, WebSocketServer } from 'ws';
import { SubscriptionEntitlementStore } from '../domain/billing/SubscriptionEntitlementStore';
import { isPremiumAiEnabled } from '../config/premiumLaunch';
import { parseBearerAuthorization, verifySupabaseJwt, type AuthenticatedUser } from './authMiddleware';
import { hasActivePremiumAccess } from './requirePremium';

const HANDSHAKE_TIMEOUT_MS = 5000;
const TURN_TIMEOUT_MS = 60_000;

export function createVoiceSocketUpgrade(
  wss: WebSocketServer,
  connect: (ws: WebSocket, user: AuthenticatedUser) => void,
) {
  const activeUsers = new Set<string>();

  return async (request: IncomingMessage, socket: Duplex, head: Buffer): Promise<void> => {
    const onSocketError = () => socket.destroy();
    socket.on('error', onSocketError);
    const deadline = setTimeout(() => socket.destroy(), HANDSHAKE_TIMEOUT_MS);
    const reject = (status: string) =>
      socket.end(`HTTP/1.1 ${status}\r\nConnection: close\r\nContent-Length: 0\r\n\r\n`);
    let reservedUser: string | undefined;
    let upgraded = false;
    try {
      const token = parseBearerAuthorization(request.headers.authorization);
      const user = token ? (await verifySupabaseJwt(token)).user : null;
      if (socket.destroyed) return;
      if (!user) { reject('401 Unauthorized'); return; }
      if (!isPremiumAiEnabled()) { reject('503 Service Unavailable'); return; }
      if (activeUsers.has(user.id)) { reject('429 Too Many Requests'); return; }
      reservedUser = user.id;
      activeUsers.add(user.id);

      if (SubscriptionEntitlementStore.isPaywallEnforced() &&
          !hasActivePremiumAccess(await SubscriptionEntitlementStore.getEntitlement(user.id))) {
        reject('402 Payment Required');
        return;
      }
      if (socket.destroyed) return;
      const quota = await SubscriptionEntitlementStore.checkAndConsumeAiQuota(user.id, 'voice');
      if (socket.destroyed) return;
      if (!quota.allowed) { reject('429 Too Many Requests'); return; }

      wss.handleUpgrade(request, socket, head, ws => {
        upgraded = true;
        socket.removeListener('error', onSocketError);
        const timer = setTimeout(() => ws.terminate(), TURN_TIMEOUT_MS);
        ws.once('close', () => {
          clearTimeout(timer);
          activeUsers.delete(user.id);
        });
        ws.on('error', () => ws.terminate());
        connect(ws, user);
      });
    } catch {
      if (!socket.destroyed) {
        if (upgraded) socket.destroy();
        else reject('503 Service Unavailable');
      }
    } finally {
      clearTimeout(deadline);
      if (!upgraded && reservedUser) activeUsers.delete(reservedUser);
    }
  };
}
