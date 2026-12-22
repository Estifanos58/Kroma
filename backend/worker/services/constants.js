/**
 * Shared MIME allow-lists, limits, and declaration/terms versions for the Kroma Worker.
 */

export const ALLOWED_IMAGE_TYPES = new Set(["image/jpeg", "image/png", "image/webp"]);
export const ALLOWED_VIDEO_TYPES = new Set(["video/mp4", "video/webm"]);
export const ALLOWED_POSTER_TYPES = new Set(["image/jpeg", "image/png", "image/webp"]);
export const SESSION_TTL_SECONDS = 600;
export const SIZE_TOLERANCE_BYTES = 1024;
export const MAX_POSTER_BYTES = 5 * 1024 * 1024;
export const RIGHTS_DECLARATION_VERSION = "1.0";
export const TERMS_VERSION = "1.0";
