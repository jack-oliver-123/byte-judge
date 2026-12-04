#!/usr/bin/env node
/**
 * PROTOTYPE / THROWAWAY — Java 21 Judge Execution Minimal Verification Runner
 *
 * Validates real Java 21 compilation, execution, BR-03 raw-byte token comparison,
 * BR-04 evidence-priority verdict classification, and combined writable quota mount
 * against criyle/go-judge:v1.14.2 (pinned by digest) in Docker.
 *
 * Non-production: does not touch user submissions, queues, databases, or shared Compose.
 */

import { execFileSync } from "node:child_process";
import fs from "node:fs";
import path from "node:path";
import { fileURLToPath } from "node:url";

const __dirname = path.dirname(fileURLToPath(import.meta.url));
const REPO_ROOT = path.resolve(__dirname, "..", "..", "..");
const LOG_FILE = path.join(REPO_ROOT, "logs", "backend", "judge", "java21-prototype-latest.log");

const CONTAINER_NAME = process.env.SANDBOX_CONTAINER || "bj-java21-proto";
const SANDBOX_PORT = Number(process.env.SANDBOX_PORT || 15059);
const BASE_URL = `http://127.0.0.1:${SANDBOX_PORT}`;
const SANDBOX_IMAGE =
  "criyle/go-judge@sha256:f364e32903a4ed8fb8cfb7cc365a8513ac5e7edafa864c34eff94e0ff9e26874";
const JDK_DIR = path.resolve(
  process.env.JDK_DIR || path.join(__dirname, "..", "..", ".local", "java21-prototype", "jdk21")
);
const MOUNT_YAML = path.join(__dirname, "mount-combined.yaml");

const ONE_MIB = 1024 * 1024;
const ENV = ["PATH=/usr/lib/jvm/bin:/usr/bin:/bin"];
const COMPILE_LIMITS = {
  cpuLimit: 30_000_000_000,
  clockLimit: 30_000_000_000,
  memoryLimit: 1024 * ONE_MIB,
  procLimit: 128,
};
const DEFAULT_RUN_LIMITS = {
  cpuLimit: 2_000_000_000,
  clockLimit: 5_000_000_000,
  memoryLimit: 512 * ONE_MIB,
  procLimit: 128,
};
const DEFAULT_JVM_FLAGS = ["-Xmx384m", "-XX:+UseSerialGC"];

const args = new Set(process.argv.slice(2));
const FRESH = args.has("--fresh");
const STOP_AFTER = args.has("--stop");

const logLines = [];
function out(line = "") {
  console.log(line);
  logLines.push(line);
}

// --- BR-03 raw-byte token comparator (ASCII 0x09..0x0D and 0x20 separators only) ---
function isAsciiSep(byte) {
  return byte === 0x20 || (byte >= 0x09 && byte <= 0x0d);
}

function tokenizeBytes(buf) {
  const tokens = [];
  let start = -1;
  for (let i = 0; i < buf.length; i++) {
    if (isAsciiSep(buf[i])) {
      if (start !== -1) {
        tokens.push(buf.subarray(start, i));
        start = -1;
      }
    } else if (start === -1) {
      start = i;
    }
  }
  if (start !== -1) tokens.push(buf.subarray(start));
  return tokens;
}

function compareBr03(actualBuf, expectedBuf) {
  const a = tokenizeBytes(actualBuf);
  const b = tokenizeBytes(expectedBuf);
  if (a.length !== b.length) return false;
  for (let i = 0; i < a.length; i++) {
    if (!a[i].equals(b[i])) return false;
  }
  return true;
}

function runBr03SelfCheck() {
  const checks = [
    ["whitespace normalization (1  2\\n vs 1\\t2)", "1  2\n", "1\t2", true],
    ["CR/LF/VT/FF separators", "a\r\nb\x0bc\x0cd", "a b c d", true],
    ["numeric format strict (1.0 vs 1)", "1.0\n", "1\n", false],
    ["case sensitivity (A vs a)", "A\n", "a\n", false],
    ["Unicode NBSP not a separator", "1 2\n", "1 2\n", false],
    ["empty vs whitespace-only", "", " \t\r\n ", true],
    ["empty vs non-empty", "", "0", false],
  ];
  let failed = 0;
  for (const [label, a, b, expected] of checks) {
    const got = compareBr03(Buffer.from(a, "utf8"), Buffer.from(b, "utf8"));
    const ok = got === expected;
    if (!ok) failed++;
    out(`  [${ok ? "PASS" : "FAIL"}] BR-03: ${label} -> ${got} (expected ${expected})`);
  }
  return failed === 0;
}

// --- Docker container lifecycle ---
function docker(dockerArgs, allowFail = false) {
  try {
    return execFileSync("docker", dockerArgs, { encoding: "utf8", stdio: ["ignore", "pipe", "pipe"] }).trim();
  } catch (err) {
    if (allowFail) return "";
    throw new Error(`docker ${dockerArgs.join(" ")} failed: ${err.stderr || err.message}`);
  }
}

async function waitReady(timeoutMs = 15000) {
  const deadline = Date.now() + timeoutMs;
  while (Date.now() < deadline) {
    try {
      const r = await fetch(`${BASE_URL}/version`);
      if (r.ok) return await r.json();
    } catch {
      // retry until container HTTP listener is up
    }
    await new Promise((r) => setTimeout(r, 250));
  }
  throw new Error(`Sandbox ${BASE_URL}/version did not become ready within ${timeoutMs}ms`);
}

async function ensureSandbox() {
  if (!fs.existsSync(path.join(JDK_DIR, "bin", "javac"))) {
    throw new Error(
      `Linux JDK 21 not found at ${JDK_DIR}. Extract Temurin 21 Linux x64 tar.gz there or set JDK_DIR.`
    );
  }
  const existing = docker(["ps", "-a", "--filter", `name=^/${CONTAINER_NAME}$`, "--format", "{{.State}}"], true);
  if (FRESH && existing) {
    docker(["rm", "-f", CONTAINER_NAME], true);
  }
  const state = docker(["ps", "-a", "--filter", `name=^/${CONTAINER_NAME}$`, "--format", "{{.State}}"], true);
  if (state !== "running") {
    if (state) docker(["rm", "-f", CONTAINER_NAME], true);
    docker([
      "run",
      "-d",
      "--name",
      CONTAINER_NAME,
      "--privileged",
      "--shm-size=256m",
      "-p",
      `127.0.0.1:${SANDBOX_PORT}:5050`,
      "-v",
      `${JDK_DIR}:/usr/lib/jvm:ro`,
      "-v",
      `${MOUNT_YAML}:/opt/mount.yaml:ro`,
      "--entrypoint",
      "/opt/go-judge",
      SANDBOX_IMAGE,
      "-http-addr=:5050",
      "-no-fallback",
    ]);
  }
  return await waitReady();
}

// --- Sandbox HTTP client with transparent cgroup retry tracking ---
let cgroupRetries = 0;

async function postRun(body) {
  for (let attempt = 1; attempt <= 4; attempt++) {
    const r = await fetch(`${BASE_URL}/run`, {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify(body),
    });
    if (!r.ok) {
      throw new Error(`HTTP ${r.status} from /run: ${await r.text()}`);
    }
    const [res] = await r.json();
    if (res.status === "Internal Error" && /cgroup/i.test(res.error || "") && attempt < 4) {
      cgroupRetries++;
      await new Promise((s) => setTimeout(s, 150 * attempt));
      continue;
    }
    return res;
  }
  throw new Error("Unreachable retry loop end");
}

async function fetchAndDeleteFile(fid) {
  const r = await fetch(`${BASE_URL}/file/${fid}`);
  const buf = r.ok ? Buffer.from(await r.arrayBuffer()) : Buffer.alloc(0);
  await fetch(`${BASE_URL}/file/${fid}`, { method: "DELETE" }).catch(() => {});
  return buf;
}

async function deleteFile(fid) {
  if (!fid) return;
  await fetch(`${BASE_URL}/file/${fid}`, { method: "DELETE" }).catch(() => {});
}

// --- BR-04 verdict classification from independent sandbox evidence ---
function hasOutputLimitError(res) {
  if (res.status === "Output Limit Exceeded") return true;
  if (!Array.isArray(res.fileError)) return false;
  return res.fileError.some((fe) => fe && fe.type === "CollectSizeExceeded");
}

function classifyCompile(res, compilerPath) {
  if (res.status === "Internal Error") {
    return { verdict: "SE", reason: `sandbox internal error: ${res.error || "unknown"}` };
  }
  if (res.status === "File Error" && res.error && res.error.includes(compilerPath)) {
    return { verdict: "SE", reason: `compiler missing: ${res.error}` };
  }
  if (res.status === "Accepted" && res.fileIds && res.fileIds["Main.class"]) {
    return { verdict: "OK", reason: "compiled" };
  }
  return { verdict: "CE", reason: `compile ${res.status} (exit=${res.exitStatus})` };
}

function classifyRun(res, limits, stdoutBuf, expectedBuf) {
  if (res.status === "Internal Error") {
    return { verdict: "SE", reason: `sandbox internal error: ${res.error || "unknown"}` };
  }
  const mle = res.status === "Memory Limit Exceeded" || (res.memory || 0) > limits.memoryLimit;
  const ole = hasOutputLimitError(res);
  const tle =
    res.status === "Time Limit Exceeded" ||
    (res.time || 0) > limits.cpuLimit ||
    (res.runTime || 0) > limits.clockLimit;
  const procHit = (res.procPeak || 0) >= limits.procLimit;

  // BR-04 priority: MLE > OLE > TLE > RE > WA
  if (mle) return { verdict: "MLE", reason: `mem=${res.memory}` };
  if (ole) {
    const overridden = res.status !== "Output Limit Exceeded" ? ` (recovered over raw ${res.status})` : "";
    return { verdict: "OLE", reason: `CollectSizeExceeded${overridden}` };
  }
  if (tle) {
    const kind = (res.time || 0) >= limits.cpuLimit ? "CPU" : "wall";
    return { verdict: "TLE", reason: `${kind} limit${procHit ? " + procPeak=limit" : ""}` };
  }
  if (res.status !== "Accepted" || res.exitStatus !== 0 || procHit) {
    return { verdict: "RE", reason: `${res.status} exit=${res.exitStatus}` };
  }
  if (!compareBr03(stdoutBuf, expectedBuf)) {
    return { verdict: "WA", reason: "BR-03 token mismatch" };
  }
  return { verdict: "AC", reason: "BR-03 exact token match" };
}

// --- Case definitions ---
const ONE_MIB_A = Buffer.alloc(ONE_MIB, "a");

const CASES = [
  {
    id: "ac",
    sample: "ac/Main.java",
    expected: "AC",
    points: [
      { input: "1 2\n", expectedOut: Buffer.from("3\n") },
      { input: "100000000000 200000000000\n", expectedOut: Buffer.from("  300000000000\t\r\n") },
    ],
  },
  {
    id: "wa-serial-stop",
    sample: "wa/Main.java",
    expected: "WA",
    points: [
      { input: "1 2\n", expectedOut: Buffer.from("3\n") },
      { input: "5 5\n", expectedOut: Buffer.from("10\n") },
    ],
  },
  {
    id: "ce",
    sample: "ce/Main.java",
    expected: "CE",
    points: [],
  },
  {
    id: "tle-cpu",
    sample: "tle-cpu/Main.java",
    expected: "TLE",
    points: [{ input: "", expectedOut: Buffer.alloc(0) }],
  },
  {
    id: "tle-wall",
    sample: "tle-wall/Main.java",
    expected: "TLE",
    points: [{ input: "", expectedOut: Buffer.alloc(0) }],
  },
  {
    id: "mle-heap",
    sample: "mle-heap/Main.java",
    expected: "MLE",
    jvmFlags: ["-Xmx2g", "-XX:+UseSerialGC"],
    points: [{ input: "", expectedOut: Buffer.alloc(0) }],
  },
  {
    id: "re-exception",
    sample: "re-exception/Main.java",
    expected: "RE",
    points: [{ input: "", expectedOut: Buffer.alloc(0) }],
  },
  {
    id: "ole-exact-1mib",
    sample: "ole-exact/Main.java",
    expected: "AC",
    points: [{ input: "", expectedOut: ONE_MIB_A }],
  },
  {
    id: "ole-over-1mib",
    sample: "ole-over/Main.java",
    expected: "OLE",
    points: [{ input: "", expectedOut: Buffer.alloc(0) }],
  },
  {
    id: "ole-under-tle",
    sample: "ole-under-tle/Main.java",
    expected: "OLE",
    points: [{ input: "", expectedOut: Buffer.alloc(0) }],
  },
  {
    id: "tmp-write-combined",
    sample: "tmp-write/Main.java",
    expected: "AC",
    points: [{ input: "", expectedOut: Buffer.from("ok\n") }],
  },
  {
    id: "se-missing-compiler",
    sample: "ac/Main.java",
    compilerPath: "/usr/lib/jvm/bin/javac-missing",
    expected: "SE",
    points: [],
  },
];

async function executeCase(spec) {
  const src = fs.readFileSync(path.join(__dirname, "samples", spec.sample), "utf8");
  const compilerPath = spec.compilerPath || "/usr/lib/jvm/bin/javac";
  const compRes = await postRun({
    requestId: `proto-c-${spec.id}`,
    cmd: [
      {
        args: [compilerPath, "-encoding", "UTF-8", "-d", "/w", "Main.java"],
        env: ENV,
        files: [{ src: "/dev/null" }, { name: "stdout", max: ONE_MIB }, { name: "stderr", max: ONE_MIB }],
        copyIn: { "Main.java": { content: src } },
        copyOutCached: ["Main.class"],
        ...COMPILE_LIMITS,
      },
    ],
  });

  const compJudge = classifyCompile(compRes, compilerPath);
  const classFid = compRes.fileIds ? compRes.fileIds["Main.class"] : null;

  if (compJudge.verdict !== "OK") {
    await deleteFile(classFid);
    const diag = (compRes.files && compRes.files.stderr ? compRes.files.stderr : compRes.error || "")
      .replace(/\s+/g, " ")
      .slice(0, 100);
    return {
      id: spec.id,
      expected: spec.expected,
      actual: compJudge.verdict,
      rawStatus: compRes.status,
      exit: compRes.exitStatus ?? "-",
      cpuMs: Math.round((compRes.time || 0) / 1e6),
      wallMs: Math.round((compRes.runTime || 0) / 1e6),
      memMiB: ((compRes.memory || 0) / ONE_MIB).toFixed(1),
      procPeak: compRes.procPeak ?? "-",
      notes: `${compJudge.reason}${diag ? ` | ${diag}` : ""}`,
    };
  }

  let finalVerdict = "AC";
  let lastRaw = "Accepted";
  let lastExit = 0;
  let maxCpuMs = 0;
  let maxWallMs = 0;
  let maxMemBytes = 0;
  let maxProcPeak = 0;
  let detailNotes = [];
  let executed = 0;

  try {
    const jvmFlags = spec.jvmFlags || DEFAULT_JVM_FLAGS;
    const limits = spec.limits || DEFAULT_RUN_LIMITS;
    for (let idx = 0; idx < spec.points.length; idx++) {
      const pt = spec.points[idx];
      const runRes = await postRun({
        requestId: `proto-r-${spec.id}-p${idx + 1}`,
        cmd: [
          {
            args: ["/usr/lib/jvm/bin/java", ...jvmFlags, "Main"],
            env: ENV,
            files: [{ content: pt.input }, { name: "stdout", max: ONE_MIB }, { name: "stderr", max: ONE_MIB }],
            copyIn: { "Main.class": { fileId: classFid } },
            copyOutCached: ["stdout", "stderr"],
            ...limits,
          },
        ],
      });
      executed++;
      const stdoutBuf = runRes.fileIds && runRes.fileIds.stdout ? await fetchAndDeleteFile(runRes.fileIds.stdout) : Buffer.alloc(0);
      if (runRes.fileIds && runRes.fileIds.stderr) await deleteFile(runRes.fileIds.stderr);

      maxCpuMs = Math.max(maxCpuMs, Math.round((runRes.time || 0) / 1e6));
      maxWallMs = Math.max(maxWallMs, Math.round((runRes.runTime || 0) / 1e6));
      maxMemBytes = Math.max(maxMemBytes, runRes.memory || 0);
      maxProcPeak = Math.max(maxProcPeak, runRes.procPeak || 0);
      lastRaw = runRes.status;
      lastExit = runRes.exitStatus ?? "-";

      const pointJudge = classifyRun(runRes, limits, stdoutBuf, pt.expectedOut);
      detailNotes.push(`p${idx + 1}:${pointJudge.verdict}(${pointJudge.reason})`);
      if (pointJudge.verdict !== "AC") {
        finalVerdict = pointJudge.verdict;
        if (idx + 1 < spec.points.length) {
          detailNotes.push(`p${idx + 2}..p${spec.points.length}:NOT_RUN`);
        }
        break;
      }
    }
  } finally {
    await deleteFile(classFid);
  }

  return {
    id: spec.id,
    expected: spec.expected,
    actual: finalVerdict,
    rawStatus: lastRaw,
    exit: lastExit,
    cpuMs: maxCpuMs,
    wallMs: maxWallMs,
    memMiB: (maxMemBytes / ONE_MIB).toFixed(1),
    procPeak: maxProcPeak,
    notes: `pts=${executed}/${spec.points.length} ${detailNotes.join("; ")}`,
  };
}

async function main() {
  out(`=== Byte Judge Java 21 Prototype Verification (${new Date().toISOString()}) ===`);
  out(`Sandbox image : ${SANDBOX_IMAGE}`);
  out(`Mount config  : ${MOUNT_YAML}`);
  out(`Linux JDK dir : ${JDK_DIR}`);

  const releaseText = fs.readFileSync(path.join(JDK_DIR, "release"), "utf8");
  const jdkVer = (releaseText.match(/^IMPLEMENTOR_VERSION="([^"]+)"/m) || [])[1] || "unknown";
  out(`JDK release   : ${jdkVer}`);

  const versionInfo = await ensureSandbox();
  out(`Sandbox /ver  : ${JSON.stringify(versionInfo)}`);
  out("");

  out("1) BR-03 Comparator Self-Check:");
  const br03Ok = runBr03SelfCheck();
  out("");

  out("2) End-to-End Java 21 Sandbox Execution Cases:");
  const results = [];
  for (const spec of CASES) {
    const r = await executeCase(spec);
    results.push(r);
    const mark = r.actual === r.expected ? "PASS" : "FAIL";
    out(
      `  [${mark}] ${r.id.padEnd(20)} exp=${r.expected.padEnd(3)} got=${r.actual.padEnd(3)} raw=${String(r.rawStatus).padEnd(22)} exit=${String(r.exit).padEnd(3)} cpu=${String(r.cpuMs).padStart(4)}ms wall=${String(r.wallMs).padStart(5)}ms mem=${String(r.memMiB).padStart(5)}MiB proc=${String(r.procPeak).padStart(3)} | ${r.notes}`
    );
  }

  const passed = results.filter((r) => r.actual === r.expected).length;
  out("");
  out(`Summary: ${passed}/${results.length} cases matched expected verdict; BR-03 self-check=${br03Ok ? "PASS" : "FAIL"}; cgroup retries=${cgroupRetries}`);

  fs.mkdirSync(path.dirname(LOG_FILE), { recursive: true });
  fs.writeFileSync(LOG_FILE, logLines.join("\n") + "\n", "utf8");
  out(`Log saved to: ${LOG_FILE}`);

  if (STOP_AFTER) {
    docker(["rm", "-f", CONTAINER_NAME], true);
    out(`Stopped and removed container ${CONTAINER_NAME}`);
  }

  if (!br03Ok || passed !== results.length) {
    process.exit(1);
  }
}

main().catch((err) => {
  console.error(err);
  process.exit(1);
});
