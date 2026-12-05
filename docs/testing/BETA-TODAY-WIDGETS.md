# Today widgets from chat

The same native intent handles typed input and final speech. “Create a widget with weather and tasks” sends those blocks to the Today editor in request order. Equivalent commands include “Izveido logrīku ar laikapstākļiem un uzdevumiem”, “Создай виджет с погодой и задачами”, and “Utwórz widżet z pogodą i zadaniami”. “Create a widget” opens an empty editor so the person can choose blocks manually. Halo uses the built-in Today blocks, with live data still subject to the existing collector and family permissions.

| Workflow | Expected result |
|---|---|
| Ask for Weather and Tasks in a typed message or final speech | The local assistant requests an editable draft with Weather before Tasks. The chat receipt tells the user to review and save it in Today. |
| Name the draft and select **Save to Today** | The saved card appears under **Saved widgets**, survives reopening Halo, and opens the existing editor. **Manage widgets** opens the full list and its existing remove workflow. |
| Open a saved widget, move a block, then select **Save changes** | The saved page keeps its identity and gets a new revision. A stale editor can reopen it or save its layout as a separate copy. |
| Select **Save as widget** on a saved layout | Review the supported blocks and choose **Add to Android home screen**. Android placement requires its own confirmation. If the page changes or is removed before the callback applies its configuration, Halo leaves the launcher's default widget configuration in place. |
| Try the direct action during Kids mode, Halo Pause, or lock-screen operation | The tool cannot dispatch the grown-up draft. A route queued before a family change cannot open the editor with its old authorization. |

`halo.instruments` owns the version 1 `halo_page_open_draft` operation. It uses `workspace.read`, direct-user authority and the local tool scope, returns only a dispatched review status and an ordered array of block IDs, and is never replayed. The in-app route contains block IDs and the family revision. The user’s request and live collector content stay out of the route. An accepted draft request has no saved page ID yet. The editor uses `AdaptivePageStore` for saves, and model-assisted edits use the existing confirmed `halo_page_save` operation. Saved launcher reviews pass their exact revision privately to the existing Android pin callback. The revision is rechecked both before dispatch and while applying the reviewed configuration.

The device acceptance pass should include spoken recognition in each enabled language, font scaling and screen rotation, a saved-page revision changed while the Android confirmation is open, and placing the widget on an actual launcher. The directly addressed tool stays on-device in both Local and Power processing modes.
