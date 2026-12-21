# Local converter verification

The calculator and the `halo.instruments` skill both use `HaloCalcEngine.convert`. This change extends the existing `halo_calc_convert` query on top of `9892a8b7`. The owner is `HaloCalcEngine` and the capability is `workspace.read`.

## Contract

The tool accepts an expression of up to 180 characters and two unit names from `CalcUnit`. The optional rate is for currency. Energy, pressure and storage use local constants. Ask for the missing unit if a request is ambiguous. A value in MB uses decimal units and a value in MiB uses binary units. Cross-category conversions are rejected.

The JSON receipt contains the decimal value as a string, the target unit symbol and a boolean manualRate flag. A successful calculation has CONFIRMED status. It changes no stored data, needs no approval, and can be repeated. There is no durable record to read back. No location, microphone, account or network access is needed for the calculation itself.

## Acceptance checks

`HaloLocalInstrumentsTest` checks the registry report for this binding, skill ownership, category defaults, invalid combinations, and agreement between the typed tool receipt and the calculator. `ToolkitDiscoveryTest` covers discovery. `HostFirstSkillAuditTest` checks the bundled skills.

| Request and expected result | Local typed | Local spoken | Power typed | Power spoken |
|---|---|---|---|---|
| Convert 1.5 kWh to kJ → 5400 kJ | NOT_RUN | NOT_RUN | NOT_RUN | NOT_RUN |
| Convert 2.4 bar to kPa → 240 kPa | NOT_RUN | NOT_RUN | NOT_RUN | NOT_RUN |
| Convert 1 GiB to MiB → 1024 MiB | NOT_RUN | NOT_RUN | NOT_RUN | NOT_RUN |

The three desktop suites above passed all 18 tests, including the empty operability report. The API 37 phone installed and launched the debug APK. Its installed SHA-256 matched the local build, `c9d9a8f4bd219200a5464cb96463288a2da1329c036626b1f9af9810cce8e959`.

The phone locked and disconnected before the physical acceptance checks above. For spoken requests verify the final transcript. For Power requests check the permitted provider and the tool receipt independently. Desktop fixtures do not demonstrate provider, microphone or device acceptance.
