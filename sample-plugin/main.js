Visage.registerCommand({
  id: "archive-or-extract",
  label: "Archive / extract",
  run: function () {
    // The sample offers both host operations as separate commands in a real plugin.
    // This starter command archives; use the Extract ZIP command for ZIP inputs.
    Visage.archiveSelected();
  }
});

Visage.registerCommand({
  id: "extract-zip",
  label: "Extract ZIP",
  run: function () {
    Visage.extractSelected();
  }
});
