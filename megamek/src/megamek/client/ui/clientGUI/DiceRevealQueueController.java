/*
 * Copyright (C) 2026 The MegaMek Team. All Rights Reserved.
 *
 * This file is part of MegaMek.
 *
 * MegaMek is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License (GPL),
 * version 3 or (at your option) any later version.
 *
 * MegaMek is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty
 * of MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.
 *
 * A copy of the GPL should have been included with this project;
 * if not, see <https://www.gnu.org/licenses/>.
 */

package megamek.client.ui.clientGUI;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.swing.SwingUtilities;

import megamek.common.Report;
import megamek.common.enums.GamePhase;
import megamek.common.game.Game;
import megamek.common.units.Entity;

/**
 * Extracts supported weapon attack rolls from the client's existing phase reports.
 * The server reports remain unchanged and continue to be shown by the normal report UI.
 */
public final class DiceRevealQueueController {
    private static final Pattern ENTITY_LINK = Pattern.compile("#entity:(\\d+)");
    private static final Pattern ROLL_TOOLTIP = Pattern.compile("rolls:\\s*(\\d+)\\s*,\\s*(\\d+)");
    private static final Pattern TARGET_NUMBER = Pattern.compile("needs\\s+(\\d+)", Pattern.CASE_INSENSITIVE);
    private static final Pattern HTML_TAG = Pattern.compile("<[^>]*>");
    private static final Set<Integer> PHYSICAL_ACTION_MESSAGES = Set.of(
          4010, 4055, 4070, 4085, 4110, 4145, 4146, 4155, 4210, 4212, 4246, 4290, 4295, 4305);

    private final ClientGUI clientGUI;
    private final Deque<DiceRevealStep> steps = new ArrayDeque<>();
    private DiceRevealDialog dialog;
    private int trackedRound = -1;
    private int trackedReportCount;

    public DiceRevealQueueController(ClientGUI clientGUI) {
        this.clientGUI = clientGUI;
        synchronizeReportCursor();
    }

    /**
     * Called for every phase change to keep a per-round cursor and only reveal newly received combat reports.
     */
    public void phaseChanged(GamePhase previousPhase) {
        Game game = clientGUI.getClient().getGame();
        int round = game.getRoundCount();
        List<Report> roundReports = game.getReports(round);

        if (round != trackedRound || roundReports.size() < trackedReportCount) {
            trackedRound = round;
            trackedReportCount = 0;
        }

        int reportCount = roundReports.size();
        if (isCombatPhase(previousPhase) && GUIPreferences.getInstance()
              .getBoolean(GUIPreferences.ADVANCED_DICE_REVEAL_ENABLED)) {
            List<Report> newReports = roundReports.subList(Math.min(trackedReportCount, reportCount), reportCount);
            List<DiceRevealStep> newSteps = extractSteps(newReports, game);
            if (!newSteps.isEmpty()) {
                SwingUtilities.invokeLater(() -> enqueue(newSteps, game));
            }
        }
        trackedReportCount = reportCount;
    }

    public void dispose() {
        steps.clear();
        if (dialog != null) {
            dialog.dispose();
            dialog = null;
        }
    }

    private void synchronizeReportCursor() {
        Game game = clientGUI.getClient().getGame();
        trackedRound = game.getRoundCount();
        trackedReportCount = game.getReports(trackedRound).size();
    }

    private static boolean isCombatPhase(GamePhase phase) {
        return phase.isFiring() || phase.isPhysical();
    }

    private void enqueue(List<DiceRevealStep> newSteps, Game game) {
        if (!GUIPreferences.getInstance().getBoolean(GUIPreferences.ADVANCED_DICE_REVEAL_ENABLED)) {
            return;
        }
        steps.addAll(newSteps);
        if (dialog == null || !dialog.isDisplayable()) {
            dialog = new DiceRevealDialog(clientGUI.getFrame(), game, this::advance, this::skipAll);
        }
        if (!dialog.isVisible()) {
            dialog.setVisible(true);
            showNextStep();
        }
    }

    private void showNextStep() {
        DiceRevealStep next = steps.pollFirst();
        if (next == null) {
            if (dialog != null) {
                dialog.dispose();
                dialog = null;
            }
            return;
        }
        dialog.showStep(next);
    }

    private void advance() {
        showNextStep();
    }

    private void skipAll() {
        steps.clear();
        if (dialog != null) {
            dialog.dispose();
            dialog = null;
        }
    }

    private static List<DiceRevealStep> extractSteps(List<Report> reports, Game game) {
        List<DiceRevealStep> result = new ArrayList<>();
        Entity attacker = null;

        for (int i = 0; i < reports.size(); i++) {
            Report report = reports.get(i);
            if (report.messageId == 3100 || report.messageId == 3101 || report.messageId == 3102
                  || report.messageId == 4005) {
                String headerText = report.text();
                int attackerId = findEntityId(headerText);
                attacker = game.getEntity(attackerId >= 0 ? attackerId : report.subject);
            }
            if (PHYSICAL_ACTION_MESSAGES.contains(report.messageId)) {
                int end = findAttackEnd(reports, i);
                Report rollReport = findReport(reports, i, end, 4025);
                if (rollReport != null) {
                    Matcher targetMatcher = TARGET_NUMBER.matcher(stripHtml(rollReport.text()));
                    Matcher rollMatcher = ROLL_TOOLTIP.matcher(rollReport.text());
                    int targetId = findEntityId(report.text());
                    if (targetId < 0) {
                        targetId = findTargetByDisplayName(game, report.text());
                    }
                    Entity target = game.getEntity(targetId);
                    if (target != null && targetMatcher.find() && rollMatcher.find()) {
                        result.add(createStep(attacker, target,
                              extractActionName(report.text()),
                              Integer.parseInt(targetMatcher.group(1)),
                              Integer.parseInt(rollMatcher.group(1)),
                              Integer.parseInt(rollMatcher.group(2)),
                              reports, reports.indexOf(rollReport), end));
                    }
                }
                i = end - 1;
                continue;
            }
            if (report.messageId != 3115 && report.messageId != 3116) {
                continue;
            }

            int end = findAttackEnd(reports, i);

            String weaponText = report.text();
            int targetId = findEntityId(weaponText);
            Entity target = game.getEntity(targetId);
            if (target != null) {
                Report targetNumberReport = findReport(reports, i, end, 3150);
                Report diceReport = findReport(reports, i, end, 3155);
                if (targetNumberReport != null && diceReport != null) {
                    Matcher targetMatcher = TARGET_NUMBER.matcher(stripHtml(targetNumberReport.text()));
                    Matcher rollMatcher = ROLL_TOOLTIP.matcher(diceReport.text());
                    if (targetMatcher.find() && rollMatcher.find()) {
                        result.add(createStep(attacker, target,
                              extractActionName(weaponText),
                              Integer.parseInt(targetMatcher.group(1)),
                              Integer.parseInt(rollMatcher.group(1)),
                              Integer.parseInt(rollMatcher.group(2)),
                              reports, diceReportIndex(reports, i, end), end));
                    }
                }
            }
            i = end - 1;
        }
        return result;
    }

    private static DiceRevealStep createStep(Entity attacker,
                                             Entity target,
                                             String actionName,
                                             int targetNumber,
                                             int die1,
                                             int die2,
                                             List<Report> reports,
                                             int diceIndex,
                                             int end) {
        StringBuilder outcomeText = new StringBuilder();
        for (int i = diceIndex + 1; i < end; i++) {
            outcomeText.append(reports.get(i).text()).append(' ');
        }
        String renderedOutcome = outcomeText.toString();
        boolean hit = !renderedOutcome.contains("class='miss'")
              && (renderedOutcome.contains("class='success'") || die1 + die2 >= targetNumber);
        List<String> hitLocations = hit ? findHitLocations(target, renderedOutcome) : List.of();
        return new DiceRevealStep(attacker == null ? "Unknown attacker" : attacker.getShortName(),
              actionName,
              targetNumber,
              die1,
              die2,
              hit,
              target.getId(),
              hitLocations,
              hit ? String.join(", ", hitLocations) : "");
    }

    private static int findAttackEnd(List<Report> reports, int start) {
        int end = start + 1;
        while (end < reports.size()) {
            int messageId = reports.get(end).messageId;
            if (messageId == 3115 || messageId == 3116 || messageId == 3100 || messageId == 3101
                  || messageId == 3102 || messageId == 4005 || PHYSICAL_ACTION_MESSAGES.contains(messageId)) {
                break;
            }
            end++;
        }
        return end;
    }

    private static int findTargetByDisplayName(Game game, String actionText) {
        String text = stripHtml(actionText);
        int at = text.indexOf(" at ");
        if (at < 0) {
            return -1;
        }
        String targetName = text.substring(at + 4).replaceAll("[;:.]+$", "").trim();
        return game.getEntitiesVector().stream()
              .filter(entity -> entity.getDisplayName().equalsIgnoreCase(targetName)
                    || entity.getShortName().equalsIgnoreCase(targetName))
              .mapToInt(Entity::getId)
              .findFirst()
              .orElse(-1);
    }

    private static Report findReport(List<Report> reports, int start, int end, int messageId) {
        for (int i = start + 1; i < end; i++) {
            if (reports.get(i).messageId == messageId) {
                return reports.get(i);
            }
        }
        return null;
    }

    private static int diceReportIndex(List<Report> reports, int start, int end) {
        for (int i = start + 1; i < end; i++) {
            if (reports.get(i).messageId == 3155) {
                return i;
            }
        }
        return end;
    }

    private static int findEntityId(String text) {
        Matcher matcher = ENTITY_LINK.matcher(text);
        int id = -1;
        while (matcher.find()) {
            id = Integer.parseInt(matcher.group(1));
        }
        return id;
    }

    private static String extractActionName(String html) {
        String text = stripHtml(html).replace("&nbsp;", " ").trim();
        int at = text.indexOf(" at ");
        return (at > 0) ? text.substring(0, at).trim() : text;
    }

    private static String stripHtml(String html) {
        return HTML_TAG.matcher(html).replaceAll("").replace("&nbsp;", " ").replace("&amp;", "&").trim();
    }

    private static List<String> findHitLocations(Entity target, String reportHtml) {
        String reportText = stripHtml(reportHtml).toLowerCase(Locale.ROOT);
        Set<String> locations = new HashSet<>();
        for (int location = 0; location < target.locations(); location++) {
            String name = target.getLocationName(location);
            if (name != null && !name.isBlank() && reportText.contains(name.toLowerCase(Locale.ROOT))) {
                locations.add(name);
            }
        }
        return locations.stream().sorted().toList();
    }
}
