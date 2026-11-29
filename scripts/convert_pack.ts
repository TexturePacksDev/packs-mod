// Converts a resource pack with the backend's own converter (origin/main export), for the mod's
// fixture installs. Usage: bun convert.ts <backend dir> <source.zip> <out.zip> <target fmt or version>
import { readFileSync, writeFileSync } from 'node:fs';
import { join } from 'node:path';

const [backend, src, out, target] = process.argv.slice(2);
const { ConfigService } = await import(join(backend, 'node_modules/@nestjs/config/dist/index.js'));
const { VersionConverterService } = await import(
  join(backend, 'src/resource-packs/version-converter/version-converter.service.ts')
);
const svc = new VersionConverterService(new ConfigService({}));
const input = readFileSync(src);
const t0 = performance.now();
const result = await svc.convert({
  archiveBuffer: input,
  fileName: 'pack.zip',
  targetSelector: /^\d+$/.test(target) ? Number(target) : target,
});
const ms = Math.round(performance.now() - t0);
writeFileSync(out, result.archiveBuffer);
console.log(
  JSON.stringify({
    ms,
    in: input.length,
    out: result.archiveBuffer.length,
    sha256: result.sha256,
    source: result.sourceFormat?.packFormat ?? result.sourceFormat,
    target: result.targetFormat?.packFormat ?? result.targetFormat,
    steps: result.appliedSteps.length,
    warnings: result.warnings.length,
  }),
);
