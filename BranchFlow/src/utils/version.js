export const APP_VERSION = '1.2.0';
export const GITHUB_REPO = 'gokultn592-netizen/Personal';
export const RELEASE_PREFIX = 'branchflow-v';

function parseSemver(ver) {
  return String(ver || '')
    .replace(/^branchflow-v?/i, '')
    .replace(/^v/i, '')
    .split('.')
    .map((n) => parseInt(n, 10) || 0);
}

function isNewerVersion(remoteVer, localVer) {
  const r = parseSemver(remoteVer);
  const l = parseSemver(localVer);
  const len = Math.max(r.length, l.length, 3);
  for (let i = 0; i < len; i++) {
    const rv = r[i] || 0;
    const lv = l[i] || 0;
    if (rv > lv) return true;
    if (rv < lv) return false;
  }
  return false;
}

export async function checkForAppUpdate() {
  const res = await fetch(`https://api.github.com/repos/${GITHUB_REPO}/releases?per_page=10`, {
    headers: { Accept: 'application/vnd.github+json' },
  });
  if (!res.ok) {
    throw new Error(`GitHub API returned ${res.status}`);
  }
  const releases = await res.json();
  const branchflowReleases = (releases || []).filter(
    (r) => !r.draft && !r.prerelease && typeof r.tag_name === 'string' && r.tag_name.startsWith(RELEASE_PREFIX)
  );
  if (branchflowReleases.length === 0) {
    return { hasUpdate: false, currentVersion: APP_VERSION, latestVersion: APP_VERSION };
  }

  // Sort highest semver first
  branchflowReleases.sort((a, b) => (isNewerVersion(a.tag_name, b.tag_name) ? -1 : 1));
  const latest = branchflowReleases[0];
  const latestVersion = latest.tag_name.replace(RELEASE_PREFIX, '');
  const apkAsset = (latest.assets || []).find((a) => a.name?.endsWith('.apk'));

  return {
    hasUpdate: isNewerVersion(latestVersion, APP_VERSION),
    currentVersion: APP_VERSION,
    latestVersion,
    downloadUrl: apkAsset?.browser_download_url || latest.html_url,
    releaseUrl: latest.html_url,
    notes: latest.body || '',
  };
}
