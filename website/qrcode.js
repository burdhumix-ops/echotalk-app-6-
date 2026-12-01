/**
 * Standalone ISO/IEC 18004 QR Code Generator (Zero external dependencies, CSP 'self' safe)
 * Supports UTF-8 Byte Mode, Error Correction Level M, Versions 1..14, optimal mask selection,
 * and crisp SVG / data-URL rendering for reliable mobile camera scanning.
 */
(function (global) {
  "use strict";

  // Level M block specifications: [version, totalCodewords, ecPerBlock, g1Count, g1Data, g2Count, g2Data]
  const VERSION_SPECS_M = [
    null,
    [1, 26, 10, 1, 16, 0, 0],
    [2, 44, 16, 1, 28, 0, 0],
    [3, 70, 26, 1, 44, 0, 0],
    [4, 100, 18, 2, 32, 0, 0],
    [5, 134, 24, 2, 43, 0, 0],
    [6, 172, 16, 4, 27, 0, 0],
    [7, 196, 18, 4, 31, 0, 0],
    [8, 242, 22, 2, 38, 2, 39],
    [9, 292, 22, 3, 36, 2, 37],
    [10, 346, 26, 4, 43, 1, 44],
    [11, 404, 30, 1, 50, 4, 51],
    [12, 466, 22, 6, 36, 2, 37],
    [13, 532, 22, 8, 37, 1, 38],
    [14, 581, 24, 4, 40, 5, 41]
  ];

  const ALIGNMENT_CENTERS = [
    null,
    [],
    [6, 18],
    [6, 22],
    [6, 26],
    [6, 30],
    [6, 34],
    [6, 22, 38],
    [6, 24, 42],
    [6, 26, 46],
    [6, 28, 50],
    [6, 30, 54],
    [6, 32, 58],
    [6, 34, 62],
    [6, 26, 46, 66]
  ];

  // Precompute GF(256) exp/log tables using primitive polynomial 0x11D
  const GF_EXP = new Uint8Array(512);
  const GF_LOG = new Uint8Array(256);
  (function initGaloisField() {
    let x = 1;
    for (let i = 0; i < 255; i++) {
      GF_EXP[i] = x;
      GF_LOG[x] = i;
      x <<= 1;
      if (x & 0x100) x ^= 0x11d;
    }
    for (let i = 255; i < 512; i++) {
      GF_EXP[i] = GF_EXP[i - 255];
    }
  })();

  function gfMul(a, b) {
    if (a === 0 || b === 0) return 0;
    return GF_EXP[GF_LOG[a] + GF_LOG[b]];
  }

  function rsGeneratorPoly(degree) {
    let poly = [1];
    for (let i = 0; i < degree; i++) {
      const next = new Array(poly.length + 1).fill(0);
      const factor = GF_EXP[i];
      for (let j = 0; j < poly.length; j++) {
        next[j] ^= poly[j];
        next[j + 1] ^= gfMul(poly[j], factor);
      }
      poly = next;
    }
    return poly;
  }

  function rsComputeRemainder(data, ecCount) {
    const gen = rsGeneratorPoly(ecCount);
    const res = new Uint8Array(data.length + ecCount);
    res.set(data, 0);
    for (let i = 0; i < data.length; i++) {
      const coef = res[i];
      if (coef !== 0) {
        for (let j = 0; j < gen.length; j++) {
          res[i + j] ^= gfMul(gen[j], coef);
        }
      }
    }
    return res.slice(data.length);
  }

  function encodeUtf8Bytes(str) {
    if (typeof TextEncoder !== "undefined") {
      return Array.from(new TextEncoder().encode(str));
    }
    const utf8 = unescape(encodeURIComponent(str));
    const arr = new Array(utf8.length);
    for (let i = 0; i < utf8.length; i++) arr[i] = utf8.charCodeAt(i);
    return arr;
  }

  function selectVersionForBytes(byteLen) {
    for (let v = 1; v < VERSION_SPECS_M.length; v++) {
      const spec = VERSION_SPECS_M[v];
      const totalDataCodewords = spec[3] * spec[4] + spec[5] * spec[6];
      const countBits = v <= 9 ? 8 : 16;
      const requiredBits = 4 + countBits + byteLen * 8;
      if (requiredBits <= totalDataCodewords * 8) {
        return v;
      }
    }
    throw new Error("Input exceeds supported QR payload capacity");
  }

  function buildCodewords(bytes, version) {
    const spec = VERSION_SPECS_M[version];
    const ecPerBlock = spec[2];
    const g1Count = spec[3];
    const g1Data = spec[4];
    const g2Count = spec[5];
    const g2Data = spec[6];
    const totalDataCW = g1Count * g1Data + g2Count * g2Data;

    const bits = [];
    function pushBits(val, len) {
      for (let i = len - 1; i >= 0; i--) {
        bits.push((val >>> i) & 1);
      }
    }

    // Mode 0100 (Byte)
    pushBits(0b0100, 4);
    pushBits(bytes.length, version <= 9 ? 8 : 16);
    for (let i = 0; i < bytes.length; i++) {
      pushBits(bytes[i], 8);
    }

    const totalDataBits = totalDataCW * 8;
    const terminatorLen = Math.min(4, totalDataBits - bits.length);
    pushBits(0, terminatorLen);
    while (bits.length % 8 !== 0) bits.push(0);

    const dataCodewords = [];
    for (let i = 0; i < bits.length; i += 8) {
      let b = 0;
      for (let j = 0; j < 8; j++) b = (b << 1) | bits[i + j];
      dataCodewords.push(b);
    }

    let padIdx = 0;
    while (dataCodewords.length < totalDataCW) {
      dataCodewords.push(padIdx % 2 === 0 ? 0xec : 0x11);
      padIdx++;
    }

    const dataBlocks = [];
    const ecBlocks = [];
    let offset = 0;
    for (let i = 0; i < g1Count; i++) {
      const slice = dataCodewords.slice(offset, offset + g1Data);
      offset += g1Data;
      dataBlocks.push(slice);
      ecBlocks.push(Array.from(rsComputeRemainder(slice, ecPerBlock)));
    }
    for (let i = 0; i < g2Count; i++) {
      const slice = dataCodewords.slice(offset, offset + g2Data);
      offset += g2Data;
      dataBlocks.push(slice);
      ecBlocks.push(Array.from(rsComputeRemainder(slice, ecPerBlock)));
    }

    const interleaved = [];
    const maxDataLen = Math.max(g1Data, g2Data);
    for (let col = 0; col < maxDataLen; col++) {
      for (let b = 0; b < dataBlocks.length; b++) {
        if (col < dataBlocks[b].length) interleaved.push(dataBlocks[b][col]);
      }
    }
    for (let col = 0; col < ecPerBlock; col++) {
      for (let b = 0; b < ecBlocks.length; b++) {
        interleaved.push(ecBlocks[b][col]);
      }
    }

    return interleaved;
  }

  function createEmptyMatrix(size) {
    const modules = new Array(size);
    const isFunction = new Array(size);
    for (let r = 0; r < size; r++) {
      modules[r] = new Uint8Array(size);
      isFunction[r] = new Uint8Array(size);
    }
    return { size, modules, isFunction };
  }

  function setFnModule(mat, r, c, dark) {
    if (r < 0 || r >= mat.size || c < 0 || c >= mat.size) return;
    mat.modules[r][c] = dark ? 1 : 0;
    mat.isFunction[r][c] = 1;
  }

  function drawFinder(mat, top, left) {
    for (let dr = -1; dr <= 7; dr++) {
      for (let dc = -1; dc <= 7; dc++) {
        const r = top + dr;
        const c = left + dc;
        if (r < 0 || r >= mat.size || c < 0 || c >= mat.size) continue;
        const inBorder = dr >= 0 && dr <= 6 && dc >= 0 && dc <= 6;
        const isDark =
          inBorder &&
          (dr === 0 || dr === 6 || dc === 0 || dc === 6 || (dr >= 2 && dr <= 4 && dc >= 2 && dc <= 4));
        setFnModule(mat, r, c, isDark);
      }
    }
  }

  function drawAlignment(mat, centerR, centerC) {
    for (let dr = -2; dr <= 2; dr++) {
      for (let dc = -2; dc <= 2; dc++) {
        const dark = Math.max(Math.abs(dr), Math.abs(dc)) !== 1;
        setFnModule(mat, centerR + dr, centerC + dc, dark);
      }
    }
  }

  function drawFunctionPatterns(mat, version) {
    const size = mat.size;
    drawFinder(mat, 0, 0);
    drawFinder(mat, 0, size - 7);
    drawFinder(mat, size - 7, 0);

    // Timing patterns
    for (let i = 8; i < size - 8; i++) {
      const dark = i % 2 === 0;
      if (!mat.isFunction[6][i]) setFnModule(mat, 6, i, dark);
      if (!mat.isFunction[i][6]) setFnModule(mat, i, 6, dark);
    }

    // Alignment patterns (only skip the 3 finder corners)
    const centers = ALIGNMENT_CENTERS[version];
    const last = centers.length - 1;
    for (let i = 0; i < centers.length; i++) {
      for (let j = 0; j < centers.length; j++) {
        if ((i === 0 && j === 0) || (i === 0 && j === last) || (i === last && j === 0)) {
          continue;
        }
        drawAlignment(mat, centers[i], centers[j]);
      }
    }

    // Reserve format info areas (before placing data bits)
    for (let i = 0; i < 9; i++) {
      if (i !== 6) {
        setFnModule(mat, 8, i, false);
        setFnModule(mat, i, 8, false);
      }
    }
    for (let i = size - 8; i < size; i++) {
      setFnModule(mat, 8, i, false);
    }
    for (let i = size - 7; i < size; i++) {
      setFnModule(mat, i, 8, false);
    }

    // Always-dark module at row (4 * version + 9) = size - 8, col 8
    setFnModule(mat, 4 * version + 9, 8, true);

    // Reserve + draw version info for version >= 7
    if (version >= 7) {
      let rem = version;
      for (let i = 0; i < 12; i++) {
        rem = (rem << 1) ^ ((rem >>> 11) * 0x1f25);
      }
      const bits = (version << 12) | rem;
      for (let i = 0; i < 18; i++) {
        const bit = ((bits >>> i) & 1) === 1;
        const a = size - 11 + (i % 3);
        const b = Math.floor(i / 3);
        setFnModule(mat, a, b, bit);
        setFnModule(mat, b, a, bit);
      }
    }
  }

  function placeDataBits(mat, codewords) {
    const size = mat.size;
    const totalBits = codewords.length * 8;
    let bitIdx = 0;
    let upward = true;

    for (let right = size - 1; right >= 1; right -= 2) {
      if (right === 6) right = 5; // Skip vertical timing column
      for (let step = 0; step < size; step++) {
        const r = upward ? size - 1 - step : step;
        for (let lr = 0; lr < 2; lr++) {
          const c = right - lr;
          if (!mat.isFunction[r][c]) {
            let dark = false;
            if (bitIdx < totalBits) {
              const byte = codewords[bitIdx >>> 3];
              dark = ((byte >>> (7 - (bitIdx & 7))) & 1) === 1;
              bitIdx++;
            }
            mat.modules[r][c] = dark ? 1 : 0;
          }
        }
      }
      upward = !upward;
    }
  }

  function maskCondition(mask, r, c) {
    switch (mask) {
      case 0: return (r + c) % 2 === 0;
      case 1: return r % 2 === 0;
      case 2: return c % 3 === 0;
      case 3: return (r + c) % 3 === 0;
      case 4: return (Math.floor(r / 2) + Math.floor(c / 3)) % 2 === 0;
      case 5: return ((r * c) % 2) + ((r * c) % 3) === 0;
      case 6: return (((r * c) % 2) + ((r * c) % 3)) % 2 === 0;
      case 7: return (((r + c) % 2) + ((r * c) % 3)) % 2 === 0;
      default: return false;
    }
  }

  function applyMask(mat, mask) {
    const size = mat.size;
    for (let r = 0; r < size; r++) {
      for (let c = 0; c < size; c++) {
        if (!mat.isFunction[r][c] && maskCondition(mask, r, c)) {
          mat.modules[r][c] ^= 1;
        }
      }
    }
  }

  function writeFormatInfo(mat, mask) {
    // EC Level M = 00
    const data = (0b00 << 3) | mask;
    let rem = data;
    for (let i = 0; i < 10; i++) {
      rem = (rem << 1) ^ ((rem >>> 9) * 0x537);
    }
    const bits = ((data << 10) | rem) ^ 0x5412;
    const size = mat.size;

    // Top-left copy: bits 0..5 along col 8 (rows 0..5), bit 6 at (7,8), bit 7 at (8,8),
    // bit 8 at (8,7), bits 9..14 along row 8 (cols 5..0)
    for (let i = 0; i <= 5; i++) setFnModule(mat, i, 8, ((bits >>> i) & 1) === 1);
    setFnModule(mat, 7, 8, ((bits >>> 6) & 1) === 1);
    setFnModule(mat, 8, 8, ((bits >>> 7) & 1) === 1);
    setFnModule(mat, 8, 7, ((bits >>> 8) & 1) === 1);
    for (let i = 9; i < 15; i++) setFnModule(mat, 8, 14 - i, ((bits >>> i) & 1) === 1);

    // Second copy: bits 0..7 along row 8 (cols size-1 .. size-8),
    // bits 8..14 along col 8 (rows size-7 .. size-1)
    for (let i = 0; i < 8; i++) setFnModule(mat, 8, size - 1 - i, ((bits >>> i) & 1) === 1);
    for (let i = 8; i < 15; i++) setFnModule(mat, size - 15 + i, 8, ((bits >>> i) & 1) === 1);
  }

  function computePenaltyScore(mat) {
    const size = mat.size;
    const m = mat.modules;
    let penalty = 0;

    // N1: 5+ adjacent same-color modules in rows & columns
    for (let r = 0; r < size; r++) {
      let runColor = m[r][0];
      let runLen = 1;
      for (let c = 1; c < size; c++) {
        if (m[r][c] === runColor) {
          runLen++;
        } else {
          if (runLen >= 5) penalty += 3 + (runLen - 5);
          runColor = m[r][c];
          runLen = 1;
        }
      }
      if (runLen >= 5) penalty += 3 + (runLen - 5);
    }

    for (let c = 0; c < size; c++) {
      let runColor = m[0][c];
      let runLen = 1;
      for (let r = 1; r < size; r++) {
        if (m[r][c] === runColor) {
          runLen++;
        } else {
          if (runLen >= 5) penalty += 3 + (runLen - 5);
          runColor = m[r][c];
          runLen = 1;
        }
      }
      if (runLen >= 5) penalty += 3 + (runLen - 5);
    }

    // N2: 2x2 same-color blocks
    for (let r = 0; r < size - 1; r++) {
      for (let c = 0; c < size - 1; c++) {
        const v = m[r][c];
        if (v === m[r][c + 1] && v === m[r + 1][c] && v === m[r + 1][c + 1]) {
          penalty += 3;
        }
      }
    }

    // N3: 1:1:3:1:1 finder-like ratio patterns
    const p1 = [1, 0, 1, 1, 1, 0, 1, 0, 0, 0, 0];
    const p2 = [0, 0, 0, 0, 1, 0, 1, 1, 1, 0, 1];
    for (let r = 0; r < size; r++) {
      for (let c = 0; c <= size - 11; c++) {
        let m1 = true;
        let m2 = true;
        for (let k = 0; k < 11; k++) {
          if (m[r][c + k] !== p1[k]) m1 = false;
          if (m[r][c + k] !== p2[k]) m2 = false;
          if (!m1 && !m2) break;
        }
        if (m1 || m2) penalty += 40;
      }
    }
    for (let c = 0; c < size; c++) {
      for (let r = 0; r <= size - 11; r++) {
        let m1 = true;
        let m2 = true;
        for (let k = 0; k < 11; k++) {
          if (m[r + k][c] !== p1[k]) m1 = false;
          if (m[r + k][c] !== p2[k]) m2 = false;
          if (!m1 && !m2) break;
        }
        if (m1 || m2) penalty += 40;
      }
    }

    // N4: dark module balance
    let darkCount = 0;
    for (let r = 0; r < size; r++) {
      for (let c = 0; c < size; c++) darkCount += m[r][c];
    }
    const percentDiff = Math.abs((darkCount * 100) / (size * size) - 50);
    penalty += Math.floor(percentDiff / 5) * 10;

    return penalty;
  }

  function encodeMatrix(text) {
    const safeText = String(text || "").trim();
    if (!safeText) {
      throw new Error("QR code text must not be empty");
    }
    const bytes = encodeUtf8Bytes(safeText);
    const version = selectVersionForBytes(bytes.length);
    const size = version * 4 + 17;
    const codewords = buildCodewords(bytes, version);

    let bestMask = 0;
    let bestScore = Infinity;
    let bestMatrix = null;

    for (let mask = 0; mask < 8; mask++) {
      const mat = createEmptyMatrix(size);
      drawFunctionPatterns(mat, version);
      placeDataBits(mat, codewords);
      applyMask(mat, mask);
      writeFormatInfo(mat, mask);
      const score = computePenaltyScore(mat);
      if (score < bestScore) {
        bestScore = score;
        bestMask = mask;
        bestMatrix = mat;
      }
    }

    return {
      version,
      mask: bestMask,
      size,
      modules: bestMatrix.modules
    };
  }

  function toSvgString(text, options) {
    const opts = options || {};
    const quietZone = typeof opts.quietZone === "number" ? opts.quietZone : 4;
    const darkColor = opts.darkColor || "#0A0F18";
    const lightColor = opts.lightColor || "#FFFFFF";
    const ariaLabel = opts.ariaLabel || "QR Code to download EchoTalks APK";
    const qr = encodeMatrix(text);
    const total = qr.size + quietZone * 2;

    const paths = [];
    for (let r = 0; r < qr.size; r++) {
      let c = 0;
      while (c < qr.size) {
        if (qr.modules[r][c] === 1) {
          const startC = c;
          while (c < qr.size && qr.modules[r][c] === 1) c++;
          paths.push(`M${startC + quietZone},${r + quietZone}h${c - startC}v1h-${c - startC}z`);
        } else {
          c++;
        }
      }
    }

    return (
      `<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 ${total} ${total}" width="100%" height="100%" ` +
      `shape-rendering="crispEdges" role="img" aria-label="${ariaLabel.replace(/"/g, "&quot;")}">` +
      `<rect width="${total}" height="${total}" fill="${lightColor}"/>` +
      `<path d="${paths.join("")}" fill="${darkColor}"/>` +
      `</svg>`
    );
  }

  function toSvgDataUrl(text, options) {
    return "data:image/svg+xml;charset=utf-8," + encodeURIComponent(toSvgString(text, options));
  }

  global.EchoQrCode = {
    encodeMatrix,
    toSvgString,
    toSvgDataUrl
  };
})(typeof window !== "undefined" ? window : globalThis);
