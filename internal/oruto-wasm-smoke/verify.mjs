import { execFileSync } from "node:child_process";
import { strict as assert } from "node:assert";

const flags = Number(process.versions.node.split(".")[0]) < 25 ? ["--experimental-wasm-exnref"] : [];
const output = execFileSync(process.execPath, [...flags, "oruto-smoke.js"], { encoding: "utf8" });
// A launcher that exits before the Java entry point completes must fail the check.
assert.equal(output.trim(), "Oruto render smoke passed");
process.stdout.write(output);
