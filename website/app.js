(function () {
  "use strict";

  const RELEASE_MANIFEST_URL = "./data/release.json";
  let currentManifest = null;
  let customQrUrl = "";

  const CANONICAL_SITE_URL = "https://echotalks-download.pages.dev/";
  const CANONICAL_APK_URL = "https://echotalks-download.pages.dev/downloads/EchoTalks-v1.0.0.apk";
  let showAndroidQr = false;
  let revealObserver = null;
  let scrollPolishBound = false;
  let activeSharePayload = null;

  function escapeText(value) {
    return typeof value === "string" ? value : String(value ?? "");
  }

  function isAndroidMobileDevice() {
    if (typeof navigator === "undefined") return false;
    const ua = navigator.userAgent || "";
    const uaData = navigator.userAgentData;
    if (uaData && typeof uaData.platform === "string" && /android/i.test(uaData.platform)) {
      return typeof uaData.mobile === "boolean" ? uaData.mobile : true;
    }
    if (!/Android/i.test(ua)) return false;
    if (/Mobile/i.test(ua)) return true;
    if (typeof window !== "undefined" && typeof window.matchMedia === "function") {
      return window.matchMedia("(pointer: coarse)").matches;
    }
    return true;
  }

  function isIosMobileDevice() {
    if (typeof navigator === "undefined") return false;
    const ua = navigator.userAgent || "";
    if (/iPhone|iPad|iPod/i.test(ua)) return true;
    return navigator.platform === "MacIntel" && navigator.maxTouchPoints > 1;
  }

  function applyDeviceInstallMode() {
    const isAndroid = isAndroidMobileDevice();
    const isIos = !isAndroid && isIosMobileDevice();
    const isMobileCompact = (isAndroid || isIos) && !showAndroidQr;
    const panelEl = document.getElementById("checksumQrPanel");
    const qrBarEl = document.getElementById("qrGeneratorBar");
    const qrEditorEl = document.getElementById("qrCustomUrlEditor");
    const qrCardEl = document.getElementById("qrPreviewTrigger");
    const androidBoxEl = document.getElementById("androidInstallBox");
    const iosBoxEl = document.getElementById("iosInstallBox");
    const toggleAndroidQrBtn = document.getElementById("toggleAndroidQrBtn");
    const toggleIosQrBtn = document.getElementById("toggleIosQrBtn");

    if (panelEl) panelEl.classList.toggle("checksum-qr-panel--android", isMobileCompact);
    if (androidBoxEl) androidBoxEl.hidden = !isAndroid;
    if (iosBoxEl) iosBoxEl.hidden = !isIos;

    if (isAndroid || isIos) {
      if (qrBarEl) qrBarEl.hidden = !showAndroidQr;
      if (qrCardEl) qrCardEl.hidden = !showAndroidQr;
      if (!showAndroidQr && qrEditorEl) qrEditorEl.hidden = true;
      if (toggleAndroidQrBtn) {
        toggleAndroidQrBtn.textContent = showAndroidQr ? "Hide QR" : "Show QR";
        toggleAndroidQrBtn.setAttribute("aria-expanded", String(showAndroidQr));
      }
      if (toggleIosQrBtn) {
        toggleIosQrBtn.textContent = showAndroidQr ? "Hide QR" : "Show QR";
        toggleIosQrBtn.setAttribute("aria-expanded", String(showAndroidQr));
      }
    } else {
      if (qrBarEl) qrBarEl.hidden = false;
      if (qrCardEl) qrCardEl.hidden = false;
    }

    return isAndroid || isIos;
  }

  function resolveMobileDownloadUrl(manifest) {
    if (customQrUrl) return customQrUrl;

    const latest = manifest && manifest.latest ? manifest.latest : null;
    const rawDownload = (latest && latest.downloadUrl) || "/downloads/EchoTalks-v1.0.0.apk";
    const mirror = latest && typeof latest.fallbackMirrorUrl === "string" ? latest.fallbackMirrorUrl.trim() : "";

    if (mirror.startsWith("https://")) {
      return mirror;
    }

    if (typeof window !== "undefined") {
      if (/^https?:\/\//i.test(rawDownload)) {
        return rawDownload;
      }
      if (window.location.protocol === "http:" || window.location.protocol === "https:") {
        try {
          const resolved = new URL(rawDownload, window.location.href).href;
          if (resolved.startsWith("http://") || resolved.startsWith("https://")) {
            return resolved;
          }
        } catch {
          // ignore fallback
        }
      }
    }

    // Default to canonical production HTTPS URL so phone cameras scan a real clickable link
    return CANONICAL_APK_URL;
  }

  function resolveSharePageUrl() {
    if (typeof window !== "undefined" && window.location) {
      const { protocol, hostname, origin, pathname } = window.location;
      const isPublicHttp =
        (protocol === "https:" || protocol === "http:") &&
        hostname &&
        hostname !== "localhost" &&
        hostname !== "127.0.0.1" &&
        hostname !== "0.0.0.0";
      if (isPublicHttp) {
        return `${origin}${pathname}`;
      }
    }
    return CANONICAL_SITE_URL;
  }

  function buildFeatureSharePayload(featureTitle, featureSummary) {
    const appName = currentManifest?.appName || "EchoTalks";
    const versionSuffix = currentManifest?.latest?.version ? ` v${currentManifest.latest.version}` : "";
    const shareUrl = resolveSharePageUrl();
    const cleanTitle = escapeText(featureTitle || `${appName}${versionSuffix} for Android`).trim();
    const cleanSummary = escapeText(featureSummary || "").trim();
    const headline = `${appName}${versionSuffix} — ${cleanTitle}`;
    const body = cleanSummary
      ? `Check out ${cleanTitle} in ${appName}${versionSuffix} for Android: ${cleanSummary}`
      : `Check out ${appName}${versionSuffix} for Android — frosted-glass messaging, live audio rooms & a living companion.`;
    return {
      featureTitle: cleanTitle,
      title: headline,
      text: body,
      url: shareUrl
    };
  }

  function renderQrIntoContainer(containerEl, urlText, altText) {
    if (!containerEl || !window.EchoQrCode) return null;
    let dataUrl = null;
    try {
      const svgString = window.EchoQrCode.toSvgString(urlText, {
        quietZone: 4,
        darkColor: "#000000",
        lightColor: "#FFFFFF",
        ariaLabel: altText
      });
      dataUrl = window.EchoQrCode.toSvgDataUrl(urlText, {
        quietZone: 4,
        darkColor: "#000000",
        lightColor: "#FFFFFF",
        ariaLabel: altText
      });

      containerEl.textContent = "";
      let rendered = false;
      try {
        const parser = new DOMParser();
        const doc = parser.parseFromString(svgString, "image/svg+xml");
        const svgEl = doc.documentElement;
        if (svgEl && svgEl.tagName.toLowerCase() === "svg") {
          svgEl.setAttribute("width", "100%");
          svgEl.setAttribute("height", "100%");
          svgEl.style.display = "block";
          svgEl.style.imageRendering = "pixelated";
          containerEl.appendChild(svgEl);
          rendered = true;
        }
      } catch {
        rendered = false;
      }

      if (!rendered) {
        const img = document.createElement("img");
        img.src = dataUrl;
        img.alt = altText;
        img.decoding = "sync";
        containerEl.appendChild(img);
      }
    } catch (err) {
      console.error("QR render error:", err);
      return null;
    }
    return dataUrl;
  }

  function updateQrCodeUI() {
    const targetUrl = resolveMobileDownloadUrl(currentManifest);
    const previewEl = document.getElementById("qrTargetUrlPreview");
    const modalUrlEl = document.getElementById("modalQrUrl");
    const versionTagEl = document.getElementById("qrVersionTag");
    const heroQrEl = document.getElementById("heroQrCode");
    const modalQrEl = document.getElementById("modalQrCode");
    const saveSvgBtn = document.getElementById("downloadQrSvgBtn");
    const modalDirectLink = document.getElementById("modalDirectDownloadLink");

    if (previewEl) previewEl.textContent = targetUrl;
    if (modalUrlEl) modalUrlEl.textContent = targetUrl;
    if (modalDirectLink) modalDirectLink.setAttribute("href", targetUrl);

    const versionStr = currentManifest?.latest?.version ? `v${currentManifest.latest.version} APK` : "Direct APK";
    if (versionTagEl) {
      versionTagEl.textContent = customQrUrl ? "Custom URL" : versionStr;
    }

    const svgDataUrl = renderQrIntoContainer(heroQrEl, targetUrl, `QR code to download ${versionStr}`);
    renderQrIntoContainer(modalQrEl, targetUrl, `Large QR code to download ${versionStr}`);

    if (saveSvgBtn && svgDataUrl) {
      saveSvgBtn.setAttribute("href", svgDataUrl);
      const safeVer = currentManifest?.latest?.version || "1.0.0";
      saveSvgBtn.setAttribute("download", `echotalks-v${safeVer}-qr.svg`);
    }
  }

  function hydrateReleaseData(manifest) {
    if (!manifest || !manifest.latest) return;
    currentManifest = manifest;
    const latest = manifest.latest;
    const downloadHref = latest.downloadUrl || "/downloads/" + (latest.fileName || "EchoTalks-latest.apk");

    document.querySelectorAll(".js-download-link").forEach((anchor) => {
      anchor.setAttribute("href", downloadHref);
      if (latest.fileName) {
        anchor.setAttribute("download", latest.fileName);
      }
    });

    const setText = (id, text) => {
      const el = document.getElementById(id);
      if (el && text) el.textContent = escapeText(text);
    };

    setText("heroVersionBadge", `v${latest.version} \u2022 Direct Android APK`);
    setText("heroMetaVersion", `${latest.version} (Build ${latest.versionCode})`);
    setText("heroMetaAndroid", latest.minAndroid);
    setText("heroMetaSize", latest.fileSize);
    setText("heroMetaPackage", manifest.packageName);
    setText("heroSha256", latest.sha256);

    setText("releaseHeading", `${manifest.appName || "EchoTalks"} v${latest.version}`);
    setText("releaseBtnLabel", `Download ${latest.fileName} (${latest.fileSize})`);
    setText("guideFileName", latest.fileName);

    setText("specPackage", manifest.packageName);
    setText("specVersion", `${latest.version} (Code ${latest.versionCode})`);
    setText("specDate", latest.releaseDate);
    setText("specMinOs", latest.minAndroid);
    setText("specTargetOs", latest.targetAndroid);
    setText("specAbi", Array.isArray(latest.architectures) ? latest.architectures.join(", ") : latest.architectures);
    setText("specSize", latest.fileSize);
    setText("specFile", latest.fileName);

    const highlightsEl = document.getElementById("releaseHighlights");
    if (highlightsEl && Array.isArray(latest.highlights) && latest.highlights.length > 0) {
      highlightsEl.innerHTML = "";
      latest.highlights.forEach((item) => {
        const li = document.createElement("li");
        li.textContent = escapeText(item);
        highlightsEl.appendChild(li);
      });
    }

    const timelineEl = document.getElementById("changelogTimeline");
    if (timelineEl && Array.isArray(manifest.history) && manifest.history.length > 0) {
      timelineEl.innerHTML = "";
      manifest.history.forEach((entry) => {
        const article = document.createElement("article");
        article.className = "glass-card timeline-item";

        const header = document.createElement("div");
        header.className = "timeline-header";

        const titleGroup = document.createElement("div");
        titleGroup.className = "timeline-title-group";

        const vChip = document.createElement("span");
        vChip.className = "version-chip";
        vChip.textContent = `v${escapeText(entry.version)}`;

        const cChip = document.createElement("span");
        cChip.className = "channel-chip";
        cChip.textContent = escapeText(entry.channel || "Release");

        titleGroup.appendChild(vChip);
        titleGroup.appendChild(cChip);

        const timeEl = document.createElement("time");
        timeEl.setAttribute("datetime", escapeText(entry.releaseDate));
        timeEl.textContent = `${escapeText(entry.releaseDate)} \u2022 ${escapeText(entry.fileSize)}`;

        header.appendChild(titleGroup);
        header.appendChild(timeEl);
        article.appendChild(header);

        const list = document.createElement("ul");
        list.className = "timeline-notes";
        (entry.notes || []).forEach((note) => {
          const li = document.createElement("li");
          li.textContent = escapeText(note);
          list.appendChild(li);
        });
        article.appendChild(list);

        if (entry.downloadUrl) {
          const dlLink = document.createElement("a");
          dlLink.href = entry.downloadUrl;
          dlLink.setAttribute("download", "");
          dlLink.className = "text-link";
          dlLink.style.display = "inline-block";
          dlLink.style.marginTop = "0.75rem";
          dlLink.textContent = `Download v${escapeText(entry.version)} APK \u2193`;
          article.appendChild(dlLink);
        }

        timelineEl.appendChild(article);
      });
    }

    const androidHintEl = document.getElementById("androidInstallHint");
    if (androidHintEl && latest.version && latest.fileSize) {
      androidHintEl.textContent = `Tap Install Now to download EchoTalks v${escapeText(latest.version)} (${escapeText(latest.fileSize)}) directly on this Android device.`;
    }
    const androidInstallBtn = document.getElementById("androidInstallNowBtn");
    if (androidInstallBtn) {
      androidInstallBtn.setAttribute("href", resolveMobileDownloadUrl(manifest));
    }

    updateQrCodeUI();
    initScrollReveal();
  }

  function clearRevealState(el) {
    if (!el) return;
    el.dataset.revealed = "true";
    el.classList.remove("reveal-pending", "is-visible");
    el.style.removeProperty("--reveal-delay");
  }

  function revealElement(el) {
    if (!el || el.dataset.revealed === "true") return;
    el.dataset.revealed = "true";

    if (revealObserver) {
      revealObserver.unobserve(el);
    }

    if (!el.classList.contains("reveal-pending")) {
      return;
    }

    el.classList.add("is-visible");

    const rawDelay = el.style.getPropertyValue("--reveal-delay") || "0ms";
    const delayMs = parseFloat(rawDelay) || 0;
    let cleaned = false;

    const cleanup = () => {
      if (cleaned) return;
      cleaned = true;
      el.removeEventListener("transitionend", onTransitionEnd);
      el.classList.remove("reveal-pending", "is-visible");
      el.style.removeProperty("--reveal-delay");
    };

    const onTransitionEnd = (e) => {
      if (e.target === el && e.propertyName === "opacity") {
        cleanup();
      }
    };

    el.addEventListener("transitionend", onTransitionEnd);
    setTimeout(cleanup, 950 + delayMs);
  }

  function revealTargetSubtree(target) {
    if (!target) return;
    revealElement(target);
    target.querySelectorAll(".reveal-pending").forEach((child) => revealElement(child));
  }

  function initScrollReveal() {
    const prefersReduced =
      typeof window !== "undefined" &&
      typeof window.matchMedia === "function" &&
      window.matchMedia("(prefers-reduced-motion: reduce)").matches;

    const allTargets = document.querySelectorAll(
      "main > .section:not(.hero), .feature-card, .screenshot-card, .timeline-item, .privacy-item"
    );

    if (prefersReduced || typeof IntersectionObserver === "undefined") {
      allTargets.forEach((el) => clearRevealState(el));
      return;
    }

    if (!revealObserver) {
      revealObserver = new IntersectionObserver(
        (entries) => {
          entries.forEach((entry) => {
            if (entry.isIntersecting || entry.intersectionRatio > 0) {
              revealElement(entry.target);
            }
          });
        },
        {
          threshold: 0.08,
          rootMargin: "0px 0px -40px 0px"
        }
      );
    }

    const foldThreshold = (window.innerHeight || 800) * 0.92;
    const sections = document.querySelectorAll("main > .section:not(.hero)");
    sections.forEach((section) => {
      if (section.dataset.revealed === "true" || section.classList.contains("reveal-pending")) {
        return;
      }
      const rect = section.getBoundingClientRect();
      if (rect.top < foldThreshold) {
        clearRevealState(section);
      } else {
        section.classList.add("reveal-pending");
        revealObserver.observe(section);
      }
    });

    const cardContainers = document.querySelectorAll(".features-grid, .screenshots-grid, .timeline, .privacy-grid");
    cardContainers.forEach((container) => {
      const cards = container.querySelectorAll(".feature-card, .screenshot-card, .timeline-item, .privacy-item");
      cards.forEach((card, index) => {
        if (card.dataset.revealed === "true" || card.classList.contains("reveal-pending")) {
          return;
        }
        const rect = card.getBoundingClientRect();
        if (rect.top < foldThreshold) {
          clearRevealState(card);
        } else {
          const delayMs = (index % 6) * 55;
          card.style.setProperty("--reveal-delay", `${delayMs}ms`);
          card.classList.add("reveal-pending");
          revealObserver.observe(card);
        }
      });
    });

    if (!scrollPolishBound) {
      scrollPolishBound = true;

      const revealHashSection = (hashValue) => {
        if (!hashValue || hashValue === "#" || hashValue === "#top") return;
        const id = hashValue.replace(/^#/, "");
        const target = document.getElementById(id);
        if (target) revealTargetSubtree(target);
      };

      if (window.location.hash) {
        revealHashSection(window.location.hash);
      }

      window.addEventListener("hashchange", () => {
        revealHashSection(window.location.hash);
      });

      document.querySelectorAll('a[href^="#"]').forEach((anchor) => {
        anchor.addEventListener("click", () => {
          const href = anchor.getAttribute("href");
          revealHashSection(href);
        });
      });

      const header = document.querySelector(".site-header");
      let ticking = false;
      const syncScrollPolish = () => {
        ticking = false;
        if (header) {
          header.classList.toggle("site-header--scrolled", window.scrollY > 18);
        }
        // Fallback sweep for iOS Safari / Android momentum scrolling
        const sweepThreshold = (window.innerHeight || 800) * 0.96;
        document.querySelectorAll(".reveal-pending:not(.is-visible)").forEach((el) => {
          const rect = el.getBoundingClientRect();
          if (rect.top < sweepThreshold) {
            revealElement(el);
          }
        });
      };
      syncScrollPolish();
      window.addEventListener(
        "scroll",
        () => {
          if (!ticking) {
            ticking = true;
            window.requestAnimationFrame(syncScrollPolish);
          }
        },
        { passive: true }
      );
    }
  }

  function showToast(message) {
    const toast = document.getElementById("toast");
    if (!toast) return;
    toast.textContent = message;
    toast.hidden = false;
    clearTimeout(showToast._timer);
    showToast._timer = setTimeout(() => {
      toast.hidden = true;
    }, 2400);
  }

  function validateCustomUrl(raw) {
    const trimmed = String(raw || "").trim();
    if (!trimmed) return "";
    if (trimmed.startsWith("/")) {
      return new URL(trimmed, window.location.href).href;
    }
    try {
      const parsed = new URL(trimmed);
      if (parsed.protocol === "https:" || parsed.protocol === "http:") {
        return parsed.href;
      }
    } catch {
      return null;
    }
    return null;
  }

  function initUi() {
    applyDeviceInstallMode();
    // Render immediate default QR code before manifest fetch finishes
    updateQrCodeUI();
    initScrollReveal();

    const toggleMobileQrHandler = () => {
      showAndroidQr = !showAndroidQr;
      applyDeviceInstallMode();
      updateQrCodeUI();
    };
    const toggleAndroidQrBtn = document.getElementById("toggleAndroidQrBtn");
    if (toggleAndroidQrBtn) {
      toggleAndroidQrBtn.addEventListener("click", toggleMobileQrHandler);
    }
    const toggleIosQrBtn = document.getElementById("toggleIosQrBtn");
    if (toggleIosQrBtn) {
      toggleIosQrBtn.addEventListener("click", toggleMobileQrHandler);
    }

    const androidInstallNowBtn = document.getElementById("androidInstallNowBtn");
    if (androidInstallNowBtn) {
      androidInstallNowBtn.addEventListener("click", () => {
        showToast("Downloading EchoTalks APK — open the downloaded file to install");
      });
    }

    // Mobile Menu
    const menuBtn = document.getElementById("mobileMenuBtn");
    const mobileNav = document.getElementById("mobileNav");
    if (menuBtn && mobileNav) {
      menuBtn.addEventListener("click", () => {
        const nextHidden = !mobileNav.hidden;
        mobileNav.hidden = nextHidden;
        menuBtn.setAttribute("aria-expanded", String(!nextHidden));
      });
      mobileNav.querySelectorAll("a").forEach((link) => {
        link.addEventListener("click", () => {
          mobileNav.hidden = true;
          menuBtn.setAttribute("aria-expanded", "false");
        });
      });
    }

    // Copy SHA-256
    const copyBtn = document.getElementById("copyShaBtn");
    const shaEl = document.getElementById("heroSha256");
    if (copyBtn && shaEl) {
      copyBtn.addEventListener("click", async () => {
        const value = shaEl.textContent.trim();
        try {
          await navigator.clipboard.writeText(value);
          showToast("SHA-256 checksum copied to clipboard");
        } catch {
          showToast("Select and copy the SHA-256 checksum manually");
        }
      });
    }

    // Copy Mobile APK Download URL
    const copyApkUrlHandler = async () => {
      const url = resolveMobileDownloadUrl(currentManifest);
      try {
        await navigator.clipboard.writeText(url);
        showToast("APK download URL copied to clipboard");
      } catch {
        showToast("Select and copy the download URL manually");
      }
    };
    const copyApkUrlBtn = document.getElementById("copyApkUrlBtn");
    const modalCopyApkUrlBtn = document.getElementById("modalCopyApkUrlBtn");
    const iosCopyApkUrlBtn = document.getElementById("iosCopyApkUrlBtn");
    if (copyApkUrlBtn) copyApkUrlBtn.addEventListener("click", copyApkUrlHandler);
    if (modalCopyApkUrlBtn) modalCopyApkUrlBtn.addEventListener("click", copyApkUrlHandler);
    if (iosCopyApkUrlBtn) iosCopyApkUrlBtn.addEventListener("click", copyApkUrlHandler);

    // Custom QR URL Generator Toggle & Form
    const toggleQrBtn = document.getElementById("toggleQrUrlBtn");
    const qrEditor = document.getElementById("qrCustomUrlEditor");
    const qrInput = document.getElementById("qrCustomUrlInput");
    const resetQrBtn = document.getElementById("resetQrUrlBtn");
    if (toggleQrBtn && qrEditor) {
      toggleQrBtn.addEventListener("click", () => {
        const nextHidden = !qrEditor.hidden;
        qrEditor.hidden = nextHidden;
        toggleQrBtn.setAttribute("aria-expanded", String(!nextHidden));
        if (!nextHidden && qrInput) {
          if (!qrInput.value) qrInput.value = resolveMobileDownloadUrl(currentManifest);
          qrInput.focus();
          qrInput.select();
        }
      });
    }
    if (qrEditor && qrInput) {
      qrEditor.addEventListener("submit", (e) => {
        e.preventDefault();
        const validated = validateCustomUrl(qrInput.value);
        if (validated === null) {
          showToast("Enter a valid https://, http://, or /downloads/... APK URL");
          return;
        }
        if (validated && window.EchoQrCode) {
          try {
            window.EchoQrCode.encodeMatrix(validated);
          } catch {
            showToast("URL is too long for a mobile-scannable QR code (max 360 chars)");
            return;
          }
        }
        customQrUrl = validated;
        updateQrCodeUI();
        showToast(validated ? "Updated mobile QR code" : "Reset QR code to official APK URL");
      });
    }
    if (resetQrBtn && qrInput) {
      resetQrBtn.addEventListener("click", () => {
        customQrUrl = "";
        qrInput.value = "";
        updateQrCodeUI();
        showToast("QR code reset to official EchoTalks APK link");
      });
    }

    // QR Enlarge Modal
    const qrModal = document.getElementById("qrModal");
    const openQrBtn = document.getElementById("openQrModalBtn");
    const qrPreviewTrigger = document.getElementById("qrPreviewTrigger");
    const closeQrBtn = document.getElementById("closeQrBtn");
    if (qrModal) {
      const openQr = () => {
        updateQrCodeUI();
        qrModal.hidden = false;
      };
      const closeQr = () => { qrModal.hidden = true; };
      if (openQrBtn) openQrBtn.addEventListener("click", openQr);
      if (qrPreviewTrigger) qrPreviewTrigger.addEventListener("click", openQr);
      if (closeQrBtn) closeQrBtn.addEventListener("click", closeQr);
      qrModal.addEventListener("click", (e) => {
        if (e.target === qrModal) closeQr();
      });
    }

    // Install Guide Modal
    const installModal = document.getElementById("installModal");
    const openInstallBtn = document.getElementById("openInstallGuideBtn");
    const closeInstallBtn = document.getElementById("closeInstallBtn");
    const closeInstallDoneBtn = document.getElementById("closeInstallDoneBtn");
    if (installModal && openInstallBtn) {
      const closeInstall = () => { installModal.hidden = true; };
      openInstallBtn.addEventListener("click", () => { installModal.hidden = false; });
      if (closeInstallBtn) closeInstallBtn.addEventListener("click", closeInstall);
      if (closeInstallDoneBtn) closeInstallDoneBtn.addEventListener("click", closeInstall);
      installModal.addEventListener("click", (e) => {
        if (e.target === installModal) closeInstall();
      });
    }

    // Screenshot Lightbox Modal
    const lightbox = document.getElementById("lightboxModal");
    const lightboxImg = document.getElementById("lightboxImg");
    const lightboxCaption = document.getElementById("lightboxCaption");
    const closeLightboxBtn = document.getElementById("closeLightboxBtn");
    if (lightbox && lightboxImg && lightboxCaption) {
      const closeLightbox = () => { lightbox.hidden = true; };
      document.querySelectorAll(".screenshot-card").forEach((card) => {
        card.addEventListener("click", () => {
          lightboxImg.src = card.getAttribute("data-full") || "";
          lightboxCaption.textContent = card.getAttribute("data-caption") || "";
          lightbox.hidden = false;
        });
      });
      if (closeLightboxBtn) closeLightboxBtn.addEventListener("click", closeLightbox);
      lightbox.addEventListener("click", (e) => {
        if (e.target === lightbox) closeLightbox();
      });
    }

    // Social Share Modal for Feature Cards
    const shareModal = document.getElementById("shareModal");
    const closeShareBtn = document.getElementById("closeShareBtn");
    const shareModalTitle = document.getElementById("shareModalTitle");
    const sharePreviewText = document.getElementById("sharePreviewText");
    const shareModalUrl = document.getElementById("shareModalUrl");
    const nativeShareBtn = document.getElementById("nativeShareBtn");
    const copyShareLinkBtn = document.getElementById("copyShareLinkBtn");
    const shareLinkX = document.getElementById("shareLinkX");
    const shareLinkWhatsapp = document.getElementById("shareLinkWhatsapp");
    const shareLinkTelegram = document.getElementById("shareLinkTelegram");
    const shareLinkFacebook = document.getElementById("shareLinkFacebook");
    const shareLinkReddit = document.getElementById("shareLinkReddit");
    const shareLinkLinkedin = document.getElementById("shareLinkLinkedin");
    let lastShareTrigger = null;

    const closeShareModal = () => {
      if (!shareModal || shareModal.hidden) return;
      shareModal.hidden = true;
      if (lastShareTrigger && typeof lastShareTrigger.focus === "function") {
        lastShareTrigger.focus();
      }
      lastShareTrigger = null;
    };

    const openShareModalForCard = (featureTitle, featureSummary, triggerEl) => {
      if (!shareModal) return;
      lastShareTrigger = triggerEl || null;
      const payload = buildFeatureSharePayload(featureTitle, featureSummary);
      activeSharePayload = payload;

      if (shareModalTitle) shareModalTitle.textContent = `Share "${payload.featureTitle}"`;
      if (sharePreviewText) sharePreviewText.textContent = payload.text;
      if (shareModalUrl) shareModalUrl.textContent = payload.url;

      const encodedUrl = encodeURIComponent(payload.url);
      const encodedText = encodeURIComponent(payload.text);
      const encodedTitle = encodeURIComponent(payload.title);
      const encodedCombined = encodeURIComponent(`${payload.text} ${payload.url}`);

      if (shareLinkX) {
        shareLinkX.setAttribute("href", `https://twitter.com/intent/tweet?text=${encodedText}&url=${encodedUrl}`);
      }
      if (shareLinkWhatsapp) {
        shareLinkWhatsapp.setAttribute("href", `https://api.whatsapp.com/send?text=${encodedCombined}`);
      }
      if (shareLinkTelegram) {
        shareLinkTelegram.setAttribute("href", `https://t.me/share/url?url=${encodedUrl}&text=${encodedText}`);
      }
      if (shareLinkFacebook) {
        shareLinkFacebook.setAttribute("href", `https://www.facebook.com/sharer/sharer.php?u=${encodedUrl}&quote=${encodedText}`);
      }
      if (shareLinkReddit) {
        shareLinkReddit.setAttribute("href", `https://www.reddit.com/submit?url=${encodedUrl}&title=${encodedTitle}`);
      }
      if (shareLinkLinkedin) {
        shareLinkLinkedin.setAttribute("href", `https://www.linkedin.com/sharing/share-offsite/?url=${encodedUrl}`);
      }
      if (nativeShareBtn) {
        nativeShareBtn.hidden = typeof navigator === "undefined" || typeof navigator.share !== "function";
      }

      shareModal.hidden = false;
      if (closeShareBtn && typeof closeShareBtn.focus === "function") {
        closeShareBtn.focus();
      }
    };

    document.querySelectorAll(".feature-card .feature-share-btn").forEach((btn) => {
      btn.addEventListener("click", () => {
        const card = btn.closest(".feature-card");
        const heading = card ? card.querySelector("h3") : null;
        const desc = card ? card.querySelector("p") : null;
        const featureTitle = (heading && heading.textContent) || btn.getAttribute("data-share-feature") || "EchoTalks";
        const featureSummary = (desc && desc.textContent) || "";
        openShareModalForCard(featureTitle, featureSummary, btn);
      });
    });

    if (shareModal) {
      if (closeShareBtn) closeShareBtn.addEventListener("click", closeShareModal);
      shareModal.addEventListener("click", (e) => {
        if (e.target === shareModal) closeShareModal();
      });
    }

    if (nativeShareBtn) {
      nativeShareBtn.addEventListener("click", async () => {
        if (typeof navigator === "undefined" || typeof navigator.share !== "function") {
          showToast("System share is not supported in this browser");
          return;
        }
        const payload = activeSharePayload || buildFeatureSharePayload("EchoTalks for Android", "");
        try {
          await navigator.share({
            title: payload.title,
            text: payload.text,
            url: payload.url
          });
          closeShareModal();
        } catch (err) {
          if (err && err.name !== "AbortError") {
            showToast("Choose a social platform above to share");
          }
        }
      });
    }

    if (copyShareLinkBtn) {
      copyShareLinkBtn.addEventListener("click", async () => {
        const payload = activeSharePayload || buildFeatureSharePayload("EchoTalks for Android", "");
        const shareSnippet = `${payload.text} ${payload.url}`;
        try {
          await navigator.clipboard.writeText(shareSnippet);
          showToast("Share message and link copied to clipboard");
        } catch {
          showToast("Copy the link displayed above manually");
        }
      });
    }

    document.addEventListener("keydown", (e) => {
      if (e.key === "Escape") {
        if (installModal) installModal.hidden = true;
        if (lightbox) lightbox.hidden = true;
        if (qrModal) qrModal.hidden = true;
        closeShareModal();
        if (mobileNav && !mobileNav.hidden) {
          mobileNav.hidden = true;
          if (menuBtn) menuBtn.setAttribute("aria-expanded", "false");
        }
      }
    });

    // Hydrate dynamically using ReleaseFetcher (pulls GitHub releases API if available, or lightweight JSON config)
    const releaseLoader =
      window.EchoReleaseFetcher && typeof window.EchoReleaseFetcher.loadLatestRelease === "function"
        ? window.EchoReleaseFetcher.loadLatestRelease()
        : fetch(RELEASE_MANIFEST_URL, { cache: "no-store" }).then((res) => (res.ok ? res.json() : null));

    Promise.resolve(releaseLoader)
      .then((data) => {
        if (data) hydrateReleaseData(data);
        // Optional mobile QR auto-redirect helper (?dl=1 or ?download=1)
        const params = new URLSearchParams(window.location.search);
        if (params.get("dl") === "1" || params.get("download") === "1") {
          const directUrl = resolveMobileDownloadUrl(data);
          if (directUrl) window.location.replace(directUrl);
        }
      })
      .catch(() => {
        // Graceful offline/file-protocol fallback keeps embedded default metadata
      });
  }

  document.addEventListener("DOMContentLoaded", initUi);
})();
