/**
 * Release Data Fetcher for EchoTalks Android
 * Automatically pulls the latest release tag, APK size, download link, and notes
 * from the GitHub Releases API (if available), or falls back seamlessly to the
 * lightweight JSON configuration (./data/release.json).
 */
(function (global) {
  "use strict";

  const LOCAL_CONFIG_URL = "./data/release.json";

  function parseHumanSize(bytes) {
    if (typeof bytes !== "number" || isNaN(bytes) || bytes <= 0) return null;
    const mb = bytes / (1024 * 1024);
    return `${mb.toFixed(1)} MB`;
  }

  function cleanVersion(tag) {
    if (!tag) return "1.0.0";
    return String(tag).trim().replace(/^v/i, "");
  }

  function parseChangelogLines(body) {
    if (!body || typeof body !== "string") return [];
    return body
      .split(/\r?\n/)
      .map((line) => line.replace(/^[-*•]\s*/, "").trim())
      .filter((line) => line.length > 0 && !line.startsWith("#"));
  }

  async function fetchFromGitHub(repoSlug) {
    if (!repoSlug || typeof repoSlug !== "string" || !repoSlug.includes("/")) {
      return null;
    }
    const cleanSlug = repoSlug.trim().replace(/^https?:\/\/github\.com\//i, "").replace(/\/+$/, "");
    const apiUrl = `https://api.github.com/repos/${cleanSlug}/releases/latest`;

    const controller = typeof AbortController !== "undefined" ? new AbortController() : null;
    const timeoutId = controller ? setTimeout(() => controller.abort(), 4000) : null;

    try {
      const res = await fetch(apiUrl, {
        headers: { Accept: "application/vnd.github.v3+json" },
        signal: controller ? controller.signal : undefined
      });
      if (!res.ok) return null;
      const data = await res.json();
      if (!data || !data.tag_name) return null;

      const assets = Array.isArray(data.assets) ? data.assets : [];
      const apkAsset = assets.find((a) => a.name && /\.apk$/i.test(a.name));

      const version = cleanVersion(data.tag_name);
      const sizeStr = apkAsset ? parseHumanSize(apkAsset.size) : null;
      const downloadUrl = apkAsset ? apkAsset.browser_download_url : null;
      const fileName = apkAsset ? apkAsset.name : `EchoTalks-v${version}.apk`;
      const releaseDate = data.published_at ? data.published_at.slice(0, 10) : new Date().toISOString().slice(0, 10);
      const notes = parseChangelogLines(data.body);

      return {
        source: "github",
        repo: cleanSlug,
        version,
        fileName,
        fileSize: sizeStr,
        downloadUrl,
        releaseDate,
        notes,
        htmlUrl: data.html_url
      };
    } catch {
      return null;
    } finally {
      if (timeoutId) clearTimeout(timeoutId);
    }
  }

  async function fetchLocalConfig() {
    try {
      const res = await fetch(LOCAL_CONFIG_URL, { cache: "no-store" });
      if (res.ok) {
        return await res.json();
      }
    } catch {
      // offline / file protocol fallback
    }
    return null;
  }

  async function loadLatestRelease(options) {
    const opts = options || {};

    // 1. Fetch local JSON configuration
    const localManifest = await fetchLocalConfig();

    // 2. Determine GitHub repo slug from options, URL query params, <meta name="github-repo">, or local config
    let repoSlug = opts.repo;
    if (!repoSlug && typeof window !== "undefined") {
      const params = new URLSearchParams(window.location.search);
      repoSlug = params.get("repo") || params.get("github_repo");
      if (!repoSlug) {
        const metaRepo = document.querySelector('meta[name="github-repo"]');
        if (metaRepo) repoSlug = metaRepo.getAttribute("content");
      }
    }
    if (!repoSlug && localManifest && localManifest.githubRepo) {
      repoSlug = localManifest.githubRepo;
    }

    // 3. Attempt to fetch latest release from GitHub API if a repo is configured
    if (repoSlug) {
      const ghRelease = await fetchFromGitHub(repoSlug);
      if (ghRelease) {
        // Merge GitHub latest release data over local configuration
        const merged = localManifest ? JSON.parse(JSON.stringify(localManifest)) : {
          appName: "EchoTalks",
          packageName: "co.znxdnd.echotalk"
        };
        merged.latest = merged.latest || {};
        merged.latest.version = ghRelease.version;
        if (ghRelease.fileSize) merged.latest.fileSize = ghRelease.fileSize;
        if (ghRelease.downloadUrl) merged.latest.downloadUrl = ghRelease.downloadUrl;
        if (ghRelease.fileName) merged.latest.fileName = ghRelease.fileName;
        if (ghRelease.releaseDate) merged.latest.releaseDate = ghRelease.releaseDate;
        if (ghRelease.notes && ghRelease.notes.length > 0) {
          merged.latest.highlights = ghRelease.notes.slice(0, 4);
        }
        merged.githubRelease = ghRelease;
        return merged;
      }
    }

    // 4. Fallback to lightweight local JSON config
    return localManifest;
  }

  global.EchoReleaseFetcher = {
    fetchFromGitHub,
    fetchLocalConfig,
    loadLatestRelease
  };
})(typeof window !== "undefined" ? window : globalThis);
