"use strict";
// Kiln: Android has no prebuilt node-addon-require-builtin binary. Node's own --expose-internals
// flag gives the same access to internal modules, so this shim forwards to require().
Object.defineProperty(exports, "__esModule", { value: true });
function requireBuiltin(moduleId) { return require(moduleId); }
function isAllowedInternalId() { return true; }
function getBindingInfo() { return { kind: "kiln-expose-internals-shim", platform: process.platform, arch: process.arch }; }
exports.requireBuiltin = requireBuiltin;
exports.isAllowedInternalId = isAllowedInternalId;
exports.getBindingInfo = getBindingInfo;
exports.default = { requireBuiltin, isAllowedInternalId, getBindingInfo };
