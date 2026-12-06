import { App as CapacitorApp } from '@capacitor/app';

export const GITHUB_REPO = 'UnifySuite/Android';
const API_URL = `https://api.github.com/repos/${GITHUB_REPO}/releases/latest`;
const FALLBACK_APK = 'UnifySuite-Mobile.apk';

export interface AndroidUpdateInfo {
  currentVersion: string;
  latestVersion: string;
  tag: string;
  notes: string;
  downloadUrl: string;
  releaseUrl: string;
}

interface GitHubAsset {
  name?: string;
  browser_download_url?: string;
}

interface GitHubReleaseResponse {
  tag_name?: string;
  body?: string;
  html_url?: string;
  assets?: GitHubAsset[];
}

export function parseVersionTuple(version: string): number[] {
  const cleaned = version.trim().replace(/^v/i, '').split('-')[0] ?? '';
  const matches = cleaned.match(/\d+/g);
  return matches ? matches.map((n) => Number.parseInt(n, 10)) : [];
}

export function isNewerVersion(current: string, latest: string): boolean {
  const cur = parseVersionTuple(current);
  const lat = parseVersionTuple(latest);
  if (cur.length === 0 || lat.length === 0) {
    return Boolean(latest && current !== latest);
  }
  const maxLen = Math.max(cur.length, lat.length);
  for (let i = 0; i < maxLen; i += 1) {
    const c = cur[i] ?? 0;
    const l = lat[i] ?? 0;
    if (l > c) return true;
    if (l < c) return false;
  }
  return false;
}

export async function getCurrentAppVersion(): Promise<string> {
  try {
    const info = await CapacitorApp.getInfo();
    if (info.version) {
      return info.version.replace(/^v/i, '');
    }
  } catch {
    // Web / non-native fallback
  }
  return (typeof __APP_VERSION__ === 'string' ? __APP_VERSION__ : '1.1.0').replace(/^v/i, '');
}

export async function checkForAndroidUpdate(): Promise<AndroidUpdateInfo | null> {
  const currentVersion = await getCurrentAppVersion();
  const controller = new AbortController();
  const timer = setTimeout(() => controller.abort(), 5000);

  try {
    const res = await fetch(API_URL, {
      headers: { Accept: 'application/vnd.github+json' },
      signal: controller.signal,
    });
    if (!res.ok) return null;

    const data = (await res.json()) as GitHubReleaseResponse;
    const rawTag = (data.tag_name ?? '').trim();
    const latestVersion = rawTag.replace(/^v/i, '');
    if (!latestVersion || !isNewerVersion(currentVersion, latestVersion)) {
      return null;
    }

    const apkAsset = (data.assets ?? []).find((a) =>
      (a.name ?? '').toLowerCase().endsWith('.apk')
    );
    const releaseUrl =
      data.html_url ?? `https://github.com/${GITHUB_REPO}/releases/tag/${rawTag}`;
    const downloadUrl =
      apkAsset?.browser_download_url ??
      `https://github.com/${GITHUB_REPO}/releases/latest/download/${FALLBACK_APK}`;

    return {
      currentVersion,
      latestVersion,
      tag: rawTag || `v${latestVersion}`,
      notes: (data.body ?? '').trim(),
      downloadUrl,
      releaseUrl,
    };
  } catch {
    return null;
  } finally {
    clearTimeout(timer);
  }
}
