export interface ParsedHmacSignature {
  timestamp: string | null;
  timestampIso: string | null;
  digestV1: string | null;
  digestShort: string | null;
  wellFormed: boolean;
}

export function parseCpqSignatureHeader(header: string | null): ParsedHmacSignature {
  if (!header || !header.trim()) {
    return {
      timestamp: null,
      timestampIso: null,
      digestV1: null,
      digestShort: null,
      wellFormed: false,
    };
  }

  let timestamp: string | null = null;
  let digestV1: string | null = null;

  for (const rawPart of header.split(",")) {
    const [rawKey, ...rest] = rawPart.trim().split("=");
    if (!rawKey || rest.length === 0) {
      continue;
    }
    const value = rest.join("=").trim();
    if (rawKey.trim() === "t" && /^\d+$/.test(value)) {
      timestamp = value;
    } else if (rawKey.trim() === "v1" && /^[0-9a-f]{64}$/i.test(value)) {
      digestV1 = value.toLowerCase();
    }
  }

  let timestampIso: string | null = null;
  if (timestamp) {
    const epochSec = Number.parseInt(timestamp, 10);
    if (Number.isFinite(epochSec)) {
      timestampIso = new Date(epochSec * 1000).toISOString();
    }
  }

  return {
    timestamp,
    timestampIso,
    digestV1,
    digestShort: digestV1 ? `${digestV1.slice(0, 12)}…${digestV1.slice(-8)}` : null,
    wellFormed: Boolean(timestamp && digestV1),
  };
}
