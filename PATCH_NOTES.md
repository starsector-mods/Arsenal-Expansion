# Arsenal Expansion - Patch Notes & Update Process

This document outlines the recent bug fixes and feature expansions applied to the Arsenal Expansion mod, particularly focusing on the Relminth research station interaction and save-game compatibility issues.

## 1. Save Game Crash Fix (`ae_phoenix_wing`)
*   **Issue:** Loading a save game would crash with `java.lang.RuntimeException: Fighter wing with id [ae_phoenix_wing] not found for faction [relminth]`.
*   **Root Cause:** The ID for the Phoenix bomber wing in `data/hulls/wing_data.csv` was incorrectly set to `phoenix_wing` instead of the expected `ae_phoenix_wing`.
*   **Resolution:** 
    *   Renamed `phoenix_wing` to `ae_phoenix_wing` in `data/hulls/wing_data.csv`.
    *   Updated the corresponding wing reference in `data/variants/kindling/kindling_lancer.variant`.

## 2. Rules Engine Parsing Crashes
*   **Issue 1:** Interactions at the Relminth research station caused `com.fs.starfarer.api.util.RuleException: java.lang.RuntimeException: Command [!] not found in packages`.
    *   **Root Cause:** Multiple condition checks (e.g., `$tag:relminth_research_station !$ae_relminth_lore_read`) were placed on the same line separated by spaces. Starsector's rules engine interprets space-separated tokens as a single expression/command.
    *   **Resolution:** Split all multiple conditions in `data/campaign/rules.csv` so that each condition is on its own newline within the CSV cell.
*   **Issue 2:** After fixing the above, a new crash occurred: `RuleException: Unmatched quotes in string: "]`.
    *   **Root Cause:** The script columns for some rules (like `aeRelminthLore1Selected`) contained literal empty quotes `""`. The tokenizer interprets `""` as a literal quote character `"`, causing an unmatched quote error.
    *   **Resolution:** Removed the illegal `""` entries, leaving the script columns properly blank.
*   **Issue 3:** The error `right side of ... cannot be an operator` appeared during dialogue option selections.
    *   **Root Cause:** Similar to Issue 1, condition checks for dialogue options were space-separated on single lines (e.g., `$tag:relminth_research_station $option == aeExploreLore1`), causing the parser to fail when evaluating the `==` operator.
    *   **Resolution:** Systematically separated all `$tag` and `$option` checks with newlines across all dialogue option rules.

## 3. Missing Dialogue Options
*   **Issue:** The initial dialogue box at the station would appear blank without any options to select.
    *   **Root Cause:** The `aeRelminthInit` rule contained `$menuState = main 0 FireAll PopulateOptions` on a single line in the script column. The engine failed to execute `FireAll PopulateOptions` because it tried to evaluate the whole line as one variable assignment.
    *   **Resolution:** Added a newline to separate `$menuState = main 0` and `FireAll PopulateOptions` in the script column, correctly triggering the population of dialogue options.

## 4. Lore Expansion & Forced Reading
*   **Feature:** The user requested the lore to be expanded and for the player to be forced to read it before salvaging or leaving.
    *   **Implementation:** 
        *   Expanded the lore chain in `data/campaign/rules.csv` from 3 dialogue nodes to 5, fleshing out the narrative of the Relminth Rebellion's final stand against the Domain.
        *   Added the condition `$ae_relminth_lore_read` to the `aeRelminthOptionSalvage` and `aeRelminthOptionLeave` dialogue triggers.
        *   These options remain hidden until the player completes the 5-part lore chain, which sets the `$ae_relminth_lore_read` variable to `true`.
*   **Bug Fix during implementation:** Dialogue options failed to advance because an extra comma in the CSV formatting pushed the option string (e.g., `100:aeExploreLore2:...`) into the "notes" column instead of the "options" column. Removed the extra commas to restore progression.

## 5. Station Salvage Cleanup
*   **Issue:** Selecting "Salvage the station" provided supplies but left the station entity on the campaign map.
    *   **Root Cause:** Providing commodities via rules does not automatically remove the interacted entity.
    *   **Resolution:** 
        *   Created a custom Java rule command `AERemoveEntity` (`jars/src/data/scripts/campaign/rulecmd/AERemoveEntity.java`) that calls `Misc.fadeAndExpire(dialog.getInteractionTarget())`.
        *   Compiled the new class into `raccoonarms.jar` via `build.sh`.
        *   Added `AERemoveEntity` to the script execution block of the `aeRelminthSalvageSelected` rule in `data/campaign/rules.csv`. The station now fades out and is permanently removed after salvaging.
