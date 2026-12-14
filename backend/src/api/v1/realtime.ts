import { Router } from 'express';
import { requireAuth } from '../../middleware/authMiddleware';
import { requirePremium } from '../../middleware/requirePremium';

const router = Router();

// The legacy mobile client and Edge Function can no longer mint a provider session.
router.post(['/admission', '/session'], requireAuth, requirePremium, (_req, res) => {
  res.setHeader('Cache-Control', 'private, no-store');
  res.status(410).json({ code: 'VOICE_CLIENT_UPGRADE_REQUIRED', error: 'Use TuneMind Voice in the updated app.' });
});

export default router;
