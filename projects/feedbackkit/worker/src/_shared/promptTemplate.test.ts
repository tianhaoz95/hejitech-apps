import assert from "node:assert/strict";
import { test } from "node:test";
import { renderPromptTemplate } from "./promptTemplate.ts";

const feedback = {
  id: "a30c5ece-bff1-45b5-802a-603fde2c206e",
  text: "Add logos for the coding agents",
  environment: { screenName: "Landing page", osName: "macOS", osVersion: "10.15.7", platform: "web", pageUrl: "https://example.com/" },
  products: [],
  logs: [],
};

test("fills every placeholder the template uses", () => {
  const out = renderPromptTemplate(
    "## User's report\n{{feedback_text}}\n## Screen\n{{screen_name}}\nOS: {{os_name}} {{os_version}}\nURL: {{page_url}}\n## Screenshot\nAt: {{screenshot_url}}",
    feedback,
    "https://raw.githubusercontent.com/o/r/HEAD/shot.png",
    null,
  );
  assert.doesNotMatch(out, /{{/ );
  assert.match(out, /Add logos for the coding agents/);
  assert.match(out, /OS: macOS 10\.15\.7/);
  assert.match(out, /At: https:\/\/raw\.githubusercontent\.com/);
});

test("appends the attachment when the template doesn't mention it", () => {
  const out = renderPromptTemplate("{{feedback_text}}", { ...feedback, attachment_filename: "trace.har" }, null, "https://s.example.com/trace.har");
  assert.match(out, /## Attachment\nThe reporter attached a file \(`trace\.har`\)\. .*https:\/\/s\.example\.com\/trace\.har/);
  assert.equal(renderPromptTemplate("File: {{attachment_url}}", feedback, null, "https://s.example.com/a").match(/s\.example\.com/g)?.length, 1);
});

test("drops the screenshot section when there's no screenshot", () => {
  const out = renderPromptTemplate("{{feedback_text}}\n## Screenshot\nAt: {{screenshot_url}}\n## Task\nFix it.", feedback, null, null);
  assert.doesNotMatch(out, /Screenshot/);
  assert.match(out, /## Task/);
});

test("appends web context when the template has no web placeholders", () => {
  assert.equal(renderPromptTemplate("{{feedback_text}}", feedback, null, null).includes("## Web context"), true);
});
