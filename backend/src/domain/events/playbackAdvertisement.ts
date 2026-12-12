const labels = new Set([
  'ad', 'advertisement', 'spotify ad', 'spotify advertisement', 'commercial break',
  'werbung', 'publicité', 'annonce publicitaire', 'anuncio', 'publicidad', 'annuncio pubblicitario', 'reklam'
]);
const placeholderArtists = new Set(['', 'unknown artist', 'unknown', 'music', 'advertisement', 'spotify', 'spotify ads', 'youtube', 'youtube music']);
const spotifyAdPublishers = new Set(['spotify', 'spotify ads', 'advertisement']);
const identifiers = ['trackId', 'track_id', 'spotifyUri', 'spotify_uri', 'uri', 'media_id', 'mediaId', 'external_uri', 'canonical_track_key'];
const adId = /^(?:spotify:ad(?:vertisement)?(?::|$)|(?:ad|advertisement|commercial):|spotify[_-]ad(?:vertisement)?(?:[_:-]|$))/;
const adFlags = ['android.media.metadata.ADVERTISEMENT', 'isAd', 'is_ad', 'isAdvertisement', 'is_advertisement'];
const adTypes = new Set(['ad', 'advertisement', 'commercial']);

const normalize = (value: unknown): string => typeof value === 'string' ? value.trim().toLowerCase() : '';

export function isPlaybackAdvertisement(track: unknown, source?: unknown): boolean {
  if (!track || typeof track !== 'object') return false;
  const item = track as Record<string, unknown>;
  if (adFlags.some(key => item[key] === true || item[key] === 1 || ['true', '1'].includes(normalize(item[key])))) return true;
  if (['currently_playing_type', 'media_type', 'content_type', 'contentType'].some(key => adTypes.has(normalize(item[key])))) return true;
  if (identifiers.some(key => adId.test(normalize(item[key])))) return true;
  const title = normalize(item.title).replace(/[.:!…]+$/, '');
  const artist = normalize(item.artist);
  const player = normalize(source ?? item.primary_source_package ?? item.source_package ?? item.sourceApp ?? item.source_player ?? item.source);
  return (labels.has(title) && placeholderArtists.has(artist)) ||
    (player === 'com.spotify.music' && spotifyAdPublishers.has(artist));
}
