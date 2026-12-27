const NUMERIC_BUILD = /^[0-9]+(\.[0-9]+)*$/;

export function compareBuilds(a: string | null | undefined, b: string | null | undefined): -1 | 0 | 1 | null {
  if (a == null || b == null || a === "" || b === "") return null;
  if (a === b) return 0;
  if (!NUMERIC_BUILD.test(a) || !NUMERIC_BUILD.test(b)) return null;
  const pa = a.split(".");
  const pb = b.split(".");
  for (let i = 0; i < Math.max(pa.length, pb.length); i++) {
    const na = BigInt(pa[i] ?? "0");
    const nb = BigInt(pb[i] ?? "0");
    if (na < nb) return -1;
    if (na > nb) return 1;
  }
  return 0;
}

export function buildIncludesFix(clientBuild: string | null | undefined, fixedInBuild: string | null | undefined): boolean {
  const cmp = compareBuilds(clientBuild, fixedInBuild);
  return cmp === null || cmp >= 0;
}
