/**
 * Maps PostgREST community_wallpapers rows to public/owner/moderator API payloads.
 */

import { buildMediaUrl } from "./r2.js";

export function mapCommunityRow(row, requestUrl, options = {}) {
  const { ownerNameFallback = "Creator", includeDownloadUrl = false, includeLikes = true } = options;
  const previewUrl = row.preview_key
    ? buildMediaUrl(requestUrl, row.preview_key)
    : (row.media_type === "IMAGE" ? buildMediaUrl(requestUrl, row.object_key) : "");
  const licenseName = Array.isArray(row.wallpaper_rights)
    ? (row.wallpaper_rights[0]?.license_name || "Creator License")
    : (row.wallpaper_rights?.license_name || "Creator License");

  const mapped = {
    id: row.id,
    owner_id: row.owner_id,
    owner_name: options.forceOwnerName ?? row.profiles?.display_name ?? ownerNameFallback,
    title: row.title,
    description: row.description || "",
    category_id: row.category_id,
    tags: Array.isArray(row.tags) ? row.tags : [],
    media_type: row.media_type,
    preview_url: previewUrl,
    moderation_status: row.moderation_status,
    visibility: row.visibility,
    likes_count: includeLikes && Array.isArray(row.wallpaper_likes) ? (row.wallpaper_likes[0]?.count || 0) : 0,
    license_name: licenseName,
    created_at: row.created_at,
  };
  if (includeDownloadUrl) {
    mapped.download_url = buildMediaUrl(requestUrl, row.object_key);
  }
  return mapped;
}
