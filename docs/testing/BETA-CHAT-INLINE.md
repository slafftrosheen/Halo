# Inline chat and connections

## Try the cards

Ask for “two slides about a Baltic weekend” or “a map of Riga and Tallinn”. Local and cloud chat routes share formatting guidance. Providers may choose another format. The following examples show the exact formats that reconstruct interactive content from the saved answer.

```halo-slides
# Riga
- Central market
- Old town
---
# Tallinn
- Town Hall Square
- Coastal walk
```

```halo-map
56.95|24.11|Riga
59.44|24.75|Tallinn
```

A closed deck can contain 24 slides with a title and up to eight content lines each. Swipe or use the page buttons. A map accepts 1–16 decimal latitude, longitude and label rows. Select pins by tapping or stepping, then zoom around the selection. The outlines show geographic context only. They are unsuitable for navigation. Halo requests neither location permission nor map tiles to render the card. Coordinates supplied by a model may be inaccurate.

[Public-domain Natural Earth](https://www.naturalearthdata.com/about/terms-of-use/) supplies the bundled [1:110m country outlines](https://github.com/nvkelso/natural-earth-vector/blob/master/geojson/ne_110m_admin_0_countries.geojson). The raw resource stores each polygon exterior as alternating longitude and latitude rounded to hundredths of a degree. There are 288 rings.

Malformed or partial fences fall back to source. Three interactive plot, slide or map blocks can render per message. Source blocks support copy, line wrapping and expansion. HTML and SVG previews are opt-in, static and inline. WebView has network, script, content, file and DOM storage access disabled. Explicit online search uses the existing query-only provider and spend review. Search and cited results stay in chat. Following a source URL can open another app.

## Files and services

- Choose a file from Attach. The Inbox import receipt previews available content from the active Workspace object. Check a PDF page, image, UTF-8 text or code sample, DOCX text or PPTX slide text before choosing an action. Previews never imply model access. The existing attachment owner determines which files can be sent. Office previews omit layout, animations and embedded media. Large or unsupported files may be unavailable. The text sample is capped at 16,384 characters. Office extraction scans at most 512 entries and 32 MiB, with up to 64 PowerPoint slides in relationship order.
- In the conversation menu choose **Apps & services**. Refresh published Android actions, inspect app permissions, manage MCP servers and open Skills. The panel shows up to 12 apps and 12 servers. For a trusted connected server it offers up to eight enabled tools. The editable draft uses a short, unambiguous identifier. No endpoint, credentials, tool description or automatic dispatch is included. Drafts are unavailable while incompatible context or review is active. Review the draft before sending it to the selected provider.
- The screen reads existing Android AppFunctions and MCP settings. The Android semantic action broker and registered MCP tools retain their normal capability, trust, family and confirmation checks. Discovery does not grant access. No external account is provisioned. The panel itself only filters existing capabilities, prepares a composer draft and links to configuration. It adds no new execution descriptor.
- Slide paging, zoom, wrapping and preview toggles are local gestures. The authoritative content is the saved turn or Workspace object. Existing saved-chat operations, provider configuration, online spend approval and Workspace handoff remain in their current owners. Private review for [code execution](B2-OFFLINE-COMMAND.md) is still separate from inline code inspection. No command output is appended to the transcript.

## Acceptance boundaries

Use ChatScenarioTest, VisualChatPlotTest, HomeToolsSheetTest, ChatVisualizationHintTest and ConsoleChartDeviceTest for the format, layout and interaction checks. Synthetic fixture tests do not establish live model formatting, speech recognition, third-party account access or authenticated web search. Check those workflows independently when authorized.
