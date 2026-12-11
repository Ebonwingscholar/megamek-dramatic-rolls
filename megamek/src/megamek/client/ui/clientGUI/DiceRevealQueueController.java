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

import java.awt.Dimension;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.swing.SwingUtilities;

import megamek.client.ui.Messages;
import megamek.common.Report;
import megamek.common.enums.GamePhase;
import megamek.common.game.Game;
import megamek.common.units.Entity;

/**
 * Extracts supported combat events from the client's existing phase reports.
 * The server reports remain unchanged and continue to be shown by the normal report UI.
 */
public final class DiceRevealQueueController {
    private static final int UNKNOWN_DAMAGE_STATE = Integer.MIN_VALUE;
    private static final Pattern ENTITY_LINK = Pattern.compile("#entity:(\\d+)");
    private static final Pattern ROLL_TOOLTIP = Pattern.compile(
          "rolls:\\s*(\\d+)(?:\\s*,\\s*(\\d+))?", Pattern.CASE_INSENSITIVE);
    private static final Pattern TARGET_NUMBER = Pattern.compile("needs\\s+(?:a\\s+)?([+-]?\\d+)",
          Pattern.CASE_INSENSITIVE);
    private static final Pattern TAC = Pattern.compile("\\btac\\b", Pattern.CASE_INSENSITIVE);
    private static final Pattern DAMAGE_AMOUNT = Pattern.compile(
          "(?:takes\\s+(\\d+)\\s+damage|([0-9]+)\\s+internal damage)", Pattern.CASE_INSENSITIVE);
    private static final Pattern ARMOR_REMAINING = Pattern.compile(
          "(\\d+)\\s+Armor remaining", Pattern.CASE_INSENSITIVE);
    private static final Pattern INTERNAL_REMAINING = Pattern.compile(
          "(\\d+)\\s+Internal Structure remaining", Pattern.CASE_INSENSITIVE);
    private static final Pattern CLUSTER_HIT = Pattern.compile(
          "(\\d+)\\s+(missile(?:\\(s\\)|s)?|shots?|rounds?)\\s+hit", Pattern.CASE_INSENSITIVE);
    private static final Pattern CLUSTER_ROLL = Pattern.compile(
          "cluster(?:\\s+damage)?\\s+roll(?:\\s*\\(2d6\\))?\\s*[:=]?\\s*(\\d+)",
          Pattern.CASE_INSENSITIVE);
    private static final Pattern HTML_TAG = Pattern.compile("<[^>]*>");
    private static final Map<String, List<String>> LOCATION_ALIASES = Map.ofEntries(
          Map.entry("front", List.of("front side", "FR")),
          Map.entry("right", List.of("right side", "RS")),
          Map.entry("left", List.of("left side", "LS")),
          Map.entry("rear", List.of("rear side", "RR", "aft")),
          Map.entry("aft", List.of("rear", "rear side", "RR")),
          Map.entry("turret", List.of("TU", "chin turret")),
          Map.entry("rotor", List.of("RO", "rotors")),
          Map.entry("frontleftleg", List.of("left front leg")),
          Map.entry("frontrightleg", List.of("right front leg")),
          Map.entry("rearleftleg", List.of("left rear leg")),
          Map.entry("rearrightleg", List.of("right rear leg")),
          Map.entry("leftwing", List.of("LWG")),
          Map.entry("rightwing", List.of("RWG")),
          Map.entry("nose", List.of("NOS")),
          Map.entry("fr", List.of("front", "front side")),
          Map.entry("rs", List.of("right", "right side")),
          Map.entry("ls", List.of("left", "left side")),
          Map.entry("rr", List.of("rear", "rear side")),
          Map.entry("tu", List.of("turret", "chin turret")),
          Map.entry("ro", List.of("rotor")));
    private static final Set<Integer> PHYSICAL_ACTION_MESSAGES = Set.of(
          4010, 4055, 4070, 4085, 4110, 4145, 4146, 4155, 4210, 4212, 4246, 4280, 4290, 4295, 4305, 4315,
          4317, 4450);

    private final ClientGUI clientGUI;
    private final Deque<List<DiceRevealStep>> steps = new ArrayDeque<>();
    private DiceRevealDialog dialog;
    private Dimension dialogSize;
    private int trackedRound = -1;
    private int trackedReportCount;
    private Map<Integer, TargetDamageState> phaseStart = Map.of();
    private int displayedSteps;
    private int totalSteps;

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
            List<List<DiceRevealStep>> newSteps = extractCards(newReports, game, phaseStart);
            if (!newSteps.isEmpty()) {
                SwingUtilities.invokeLater(() -> enqueue(newSteps, game));
            }
        }
        trackedReportCount = reportCount;
        phaseStart = isCombatPhase(game.getPhase()) ? capturePhaseStart(game) : Map.of();
    }

    public void dispose() {
        steps.clear();
        if (dialog != null) {
            closeDialog();
        }
    }

    private void synchronizeReportCursor() {
        Game game = clientGUI.getClient().getGame();
        trackedRound = game.getRoundCount();
        trackedReportCount = game.getReports(trackedRound).size();
    }

    private static boolean isCombatPhase(GamePhase phase) {
        return phase.isFiring() || phase.isPhysical() || phase.isEnd();
    }

    private void enqueue(List<List<DiceRevealStep>> newSteps, Game game) {
        if (!GUIPreferences.getInstance().getBoolean(GUIPreferences.ADVANCED_DICE_REVEAL_ENABLED)) {
            return;
        }
        steps.addAll(newSteps);
        totalSteps += newSteps.size();
        if (dialog == null || !dialog.isDisplayable()) {
            dialog = new DiceRevealDialog(clientGUI, game, this::advance, this::skipAll, dialogSize);
        }
        if (!dialog.isVisible()) {
            dialog.setVisible(true);
            showNextStep();
        }
    }

    private void showNextStep() {
        List<DiceRevealStep> next = steps.pollFirst();
        if (next == null) {
            if (dialog != null) {
                closeDialog();
            }
            displayedSteps = 0;
            totalSteps = 0;
            return;
        }
        dialog.showCard(next, ++displayedSteps, totalSteps);
    }

    private void advance() {
        showNextStep();
    }

    private void skipAll() {
        steps.clear();
        displayedSteps = 0;
        totalSteps = 0;
        if (dialog != null) {
            closeDialog();
        }
    }

    private void closeDialog() {
        dialogSize = dialog.getSize();
        dialog.dispose();
        dialog = null;
    }

    static List<DiceRevealStep> extractSteps(List<Report> reports, Game game) {
        return extractSteps(reports, game, Map.of());
    }

    static Map<Integer, TargetDamageState> capturePhaseStart(Game game) {
        Map<Integer, TargetDamageState> snapshot = new HashMap<>();
        for (Entity entity : game.getEntitiesVector()) {
            snapshot.put(entity.getId(), new TargetDamageState(entity));
        }
        return snapshot;
    }

    static List<DiceRevealStep> extractSteps(List<Report> reports, Game game,
                                              Map<Integer, TargetDamageState> baseline) {
        return extractSteps(reports, game, baseline, null);
    }

    static List<List<DiceRevealStep>> extractCards(List<Report> reports, Game game,
                                                    Map<Integer, TargetDamageState> baseline) {
        List<Integer> sizes = new ArrayList<>();
        List<DiceRevealStep> steps = extractSteps(reports, game, baseline, sizes);
        List<List<DiceRevealStep>> cards = new ArrayList<>();
        int offset = 0;
        for (int size : sizes) {
            cards.add(List.copyOf(steps.subList(offset, offset + size)));
            offset += size;
        }
        return cards;
    }

    private static List<DiceRevealStep> extractSteps(List<Report> reports, Game game,
                                                     Map<Integer, TargetDamageState> baseline,
                                                     List<Integer> cardSizes) {
        if (cardSizes != null) {
            reports = reports.stream().filter(report -> report.messageId != 6072
                  || !stripHtml(report.text()).toLowerCase(Locale.ROOT).contains("searchlight")).toList();
        }
        List<DiceRevealStep> result = new ArrayList<>();
        Entity attacker = null;
        Entity checkSubject = null;
        int checkSection = 0;

        for (int i = 0; i < reports.size(); i++) {
            Report report = reports.get(i);
            if (report.messageId == 3900 || report.messageId == 3901) {
                checkSection = report.messageId;
                checkSubject = null;
                continue;
            }
            if (cardSizes != null && isPhaseCheckStart(report.messageId, checkSection)) {
                int firstStep = result.size();
                int rollIndex = i;
                if (report.messageId == 2180 || report.messageId == 2280 || report.messageId == 2291) {
                    int next = i + 1;
                    while (next < reports.size() && (reports.get(next).messageId == 2285
                          || reports.get(next).messageId == 2291 && report.messageId == 2280)) {
                        next++;
                    }
                    if (next < reports.size() && isPilotingResult(reports.get(next).messageId)) {
                        rollIndex = next;
                    }
                }
                Entity subject = resolveSubject(game, report, checkSubject);
                checkSubject = subject;
                String text = summarizeReports(reports, i, rollIndex + 1);
                String title = Messages.getString(checkSection == 3900
                      ? "DiceRevealDialog.pilotingCheck" : "DiceRevealDialog.consciousnessCheck");
                DiceRevealStep check = createEventStep(subject, checkSection == 3900
                            ? DiceRevealStep.EventType.PSR : DiceRevealStep.EventType.PILOT,
                      text, findRoll(reports, rollIndex, rollIndex + 1), List.of());
                result.add(new DiceRevealStep(check.attackerName(), check.attackerUnitId(), title,
                      check.targetNumber(), check.die1(), check.die2(), check.hit(), check.targetName(),
                      check.clusterSummary(), check.targetUnitId(), check.hitLocations(), check.damageSummary(),
                      check.damageChanges(), check.beforeAttack(), check.afterAttack(), check.kind(), title, text));
                int end = rollIndex + 1;
                int attackEnd = findAttackEnd(reports, rollIndex);
                while (end < attackEnd && reports.get(end).messageId != 3900
                      && reports.get(end).messageId != 3901
                      && !isPhaseCheckStart(reports.get(end).messageId, checkSection)) {
                    end++;
                }
                appendDetails(result, reports, rollIndex + 1, end, game, subject, true);
                cardSizes.add(result.size() - firstStep);
                i = end - 1;
                continue;
            }
            if (report.messageId == 3100 || report.messageId == 3101 || report.messageId == 3102
                  || report.messageId == 4005) {
                checkSection = 0;
                String headerText = report.text();
                int attackerId = findEntityId(headerText);
                attacker = findEntity(game, attackerId >= 0 ? attackerId : reportSubject(report));
            }
            if (PHYSICAL_ACTION_MESSAGES.contains(report.messageId)) {
                checkSection = 0;
                int end = findAttackEnd(reports, i);
                int firstStep = result.size();
                Report rollReport = findReport(reports, i, end, 4025);
                boolean addedAttack = false;
                if (rollReport != null) {
                    Matcher targetMatcher = TARGET_NUMBER.matcher(stripHtml(rollReport.text()));
                    Matcher rollMatcher = ROLL_TOOLTIP.matcher(rollReport.text());
                    int targetId = findEntityId(report.text());
                    if (targetId < 0) {
                        targetId = findTargetByDisplayName(game, report.text());
                    }
                    Entity target = findEntity(game, targetId);
                    if (target != null && targetMatcher.find() && rollMatcher.find()) {
                        result.add(createStep(attacker, target,
                              extractActionName(report.text()),
                              Integer.parseInt(targetMatcher.group(1)),
                              Integer.parseInt(rollMatcher.group(1)),
                              rollMatcher.group(2) == null ? 0 : Integer.parseInt(rollMatcher.group(2)),
                              reports, reports.indexOf(rollReport), end, true));
                        addedAttack = true;
                    }
                }
                if (!addedAttack) {
                    String attackText = summarizeReports(reports, i, end);
                    result.add(createEventStep(attacker, DiceRevealStep.EventType.PHYSICAL,
                          attackText, findRoll(reports, i, Math.min(end, i + 2)), List.of()));
                }
                if (cardSizes != null && addedAttack) {
                    splitAttack(result, firstStep, reports, reports.indexOf(rollReport) + 1, end, game);
                } else {
                    appendSecondaryEvents(result, reports, i, end, game, attacker, true);
                }
                if (cardSizes != null) {
                    cardSizes.add(result.size() - firstStep);
                }
                i = end - 1;
                continue;
            }
            if (report.messageId != 3115 && report.messageId != 3116) {
                DiceRevealStep.EventType eventType = eventType(report);
                if (eventType != null) {
                    int next = appendStandaloneEvent(result, reports, i, game, eventType);
                    if (cardSizes != null) {
                        cardSizes.add(1);
                    }
                    i = next - 1;
                }
                continue;
            }

            checkSection = 0;
            int end = findAttackEnd(reports, i);
            int firstStep = result.size();

            String weaponText = report.text();
            int targetId = findEntityId(weaponText);
            Entity target = findEntity(game, targetId);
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
                              rollMatcher.group(2) == null ? 0 : Integer.parseInt(rollMatcher.group(2)),
                              reports, diceReportIndex(reports, i, end), end, false));
                    }
                }
            }
            if (cardSizes != null && result.size() > firstStep) {
                splitAttack(result, firstStep, reports, diceReportIndex(reports, i, end) + 1, end, game);
            } else {
                int secondaryStart = result.size();
                appendSecondaryEvents(result, reports, i, end, game, attacker, false);
                if (cardSizes != null) {
                    for (int j = secondaryStart; j < result.size(); j++) {
                        cardSizes.add(1);
                    }
                }
            }
            if (cardSizes != null && firstStep < result.size()
                  && result.get(firstStep).kind() == DiceRevealStep.Kind.ATTACK) {
                cardSizes.add(result.size() - firstStep);
            }
            i = end - 1;
        }
        reconstructDamageChanges(result, game, baseline);
        return result;
    }

    private static boolean isPilotingResult(int messageId) {
        return messageId == 2185 || messageId == 2190 || messageId == 2193
              || messageId == 2299 || messageId == 2300 || messageId == 2306;
    }

    private static boolean isPhaseCheckStart(int messageId, int section) {
        return section == 3900 && (messageId == 2180 || messageId == 2275 || messageId == 2280
              || messageId == 2291 || isPilotingResult(messageId))
              || section == 3901 && (messageId == 6029 || messageId == 6030);
    }

    private static DiceRevealStep createStep(Entity attacker,
                                             Entity target,
                                             String actionName,
                                             int targetNumber,
                                             int die1,
                                             int die2,
                                             List<Report> reports,
                                             int diceIndex,
                                             int end,
                                             boolean physical) {
        Boolean reportedHit = null;
        for (int i = diceIndex + 1; i < end; i++) {
            Report report = reports.get(i);
            if (eventType(report) != null || isDamageReport(report.messageId)) {
                break;
            }
            String text = report.text();
            if (text.contains("class='miss'")) {
                reportedHit = false;
                break;
            } else if (text.contains("class='success'")) {
                reportedHit = true;
                break;
            }
        }
        boolean hit = reportedHit == null ? die1 + die2 >= targetNumber : reportedHit;
        String clusterSummary = extractClusterSummary(reports, diceIndex + 1, end);
        int damageEnd = diceIndex + 1;
        while (damageEnd < end) {
            DiceRevealStep.EventType type = eventType(reports.get(damageEnd));
            if (type != null && type != DiceRevealStep.EventType.CRITICAL) {
                break;
            }
            damageEnd++;
        }
        List<DiceRevealStep.DamageLocationChange> damageChanges = collectDamageDetails(target, reports,
              diceIndex + 1, damageEnd);
        List<String> hitLocations = hit
              ? damageChanges.stream().map(DiceRevealStep.DamageLocationChange::locationName).distinct().toList()
              : List.of();
        return new DiceRevealStep(attacker == null ? "Unknown attacker" : attacker.getDisplayName(),
              attacker == null ? Entity.NONE : attacker.getId(),
              actionName,
              targetNumber,
              die1,
              die2,
              hit,
              target.getDisplayName(),
              clusterSummary,
              target.getId(),
              hitLocations,
              hit ? damageSummary(damageChanges, hitLocations) : "",
              hit ? damageChanges : List.of(),
              List.of(),
              List.of(),
              DiceRevealStep.Kind.ATTACK,
              physical ? DiceRevealStep.EventType.PHYSICAL.label() : "",
              "");
    }

    private static void splitAttack(List<DiceRevealStep> steps, int index, List<Report> reports,
                                    int start, int end, Game game) {
        DiceRevealStep attack = steps.get(index);
        steps.set(index, new DiceRevealStep(attack.attackerName(), attack.attackerUnitId(), attack.actionName(),
              attack.targetNumber(), attack.die1(), attack.die2(), attack.hit(), attack.targetName(), "",
              attack.targetUnitId(), List.of(), "", List.of(), List.of(), List.of(),
              attack.kind(), attack.eventLabel(), attack.eventText()));
        Entity target = findEntity(game, attack.targetUnitId());
        appendDetails(steps, reports, start, end, game, target, false);
    }

    private static void appendDetails(List<DiceRevealStep> steps, List<Report> reports,
                                      int start, int end, Game game, Entity target, boolean detailsStarted) {
        Map<Integer, DiceRevealStep.DamageLocationChange> lastLocations = new HashMap<>();
        Entity context = target;
        for (int i = start; i < end; i++) {
            Report report = reports.get(i);
            RollValues roll = findRoll(reports, i, i + 1);
            DiceRevealStep.EventType type = eventType(report);
            if (isDamageReport(report.messageId)) {
                detailsStarted = true;
                Entity subject = resolveSubject(game, report, context);
                int next = i + 1;
                while (next < end && !isDamageReport(reports.get(next).messageId)
                      && (eventType(reports.get(next)) == null || isSearchlightDestroyed(reports.get(next)))
                      && findRoll(reports, next, next + 1) == null
                      && !isAttackDetail(reports.get(next).messageId)) {
                    next++;
                }
                List<DiceRevealStep.DamageLocationChange> damage = subject == null ? List.of()
                      : collectDamageDetails(subject, reports, i, next);
                if (!damage.isEmpty()) {
                    if (type == DiceRevealStep.EventType.CRITICAL) {
                        damage = damage.stream().map(change -> new DiceRevealStep.DamageLocationChange(
                              change.location(), change.locationName(), change.rear(), change.armorDamage(),
                              change.internalDamage(), true, change.destroyed(), change.armorBefore(),
                              change.armorAfter(), change.internalBefore(), change.internalAfter())).toList();
                    }
                    context = subject;
                    lastLocations.put(subject.getId(), damage.getLast());
                    steps.add(createEventStep(subject, DiceRevealStep.EventType.PHYSICAL,
                          type == DiceRevealStep.EventType.CRITICAL ? cleanEventText(report.text()) : "", roll, damage));
                } else {
                    String text = cleanEventText(report.text());
                    if (hasMeaningfulText(text) || roll != null) {
                        steps.add(createEventStep(subject, DiceRevealStep.EventType.PHYSICAL,
                              hasMeaningfulText(text) ? text : "", roll, List.of()));
                    }
                }
                for (int j = i + 1; j < next; j++) {
                    if (isSearchlightDestroyed(reports.get(j))) {
                        steps.add(createEventStep(subject, DiceRevealStep.EventType.DESTROYED,
                              cleanEventText(reports.get(j).text()), null, List.of()));
                    }
                }
                i = next - 1;
            } else if (type != null || isAttackDetail(report.messageId) || roll != null || detailsStarted) {
                detailsStarted = true;
                Entity subject = type == null ? context : resolveSubject(game, report, context);
                if (subject != null && type != null) {
                    context = subject;
                }
                List<DiceRevealStep.DamageLocationChange> damage = List.of();
                if (subject != null && (report.messageId == 3405 || report.messageId == 4135)) {
                    int location = findLocation(subject, stripHtml(report.text()));
                    if (location != Entity.LOC_NONE) {
                        lastLocations.put(subject.getId(), new DiceRevealStep.DamageLocationChange(
                              location, subject.getLocationName(location), isRearLocation(subject, location, report.text()),
                              0, 0, false, false, -1, UNKNOWN_DAMAGE_STATE, -1, UNKNOWN_DAMAGE_STATE));
                    }
                }
                if (type == DiceRevealStep.EventType.CRITICAL && subject != null) {
                    DiceRevealStep.DamageLocationChange previous = lastLocations.get(subject.getId());
                    int location = findLocation(subject, stripHtml(report.text()));
                    if (location == Entity.LOC_NONE && previous != null) {
                        location = previous.location();
                    }
                    if (location != Entity.LOC_NONE) {
                        boolean rear = previous != null && previous.location() == location && previous.rear();
                        damage = List.of(new DiceRevealStep.DamageLocationChange(location,
                              subject.getLocationName(location), rear, 0, 0, true, false,
                              -1, UNKNOWN_DAMAGE_STATE, -1, UNKNOWN_DAMAGE_STATE));
                        lastLocations.put(subject.getId(), damage.getFirst());
                    }
                }
                String text = cleanEventText(report.text());
                if (hasMeaningfulText(text) || roll != null || !damage.isEmpty()) {
                    steps.add(createEventStep(subject, type == null ? DiceRevealStep.EventType.PHYSICAL : type,
                          hasMeaningfulText(text) ? text : "", roll, damage));
                }
            }
        }
    }

    private static boolean hasMeaningfulText(String text) {
        return text.codePoints().anyMatch(Character::isLetterOrDigit);
    }

    private static boolean isSearchlightDestroyed(Report report) {
        return report.messageId == 6071 && stripHtml(report.text()).toLowerCase(Locale.ROOT).contains("searchlight");
    }

    private static boolean isAttackDetail(int messageId) {
        return messageId == 3325 || messageId == 3326 || messageId == 3405 || messageId == 4135
              || messageId == 6315 || messageId == 6320 || messageId == 6325 || messageId == 6328
              || messageId == 6335 || messageId == 6340;
    }

    private static void appendSecondaryEvents(List<DiceRevealStep> steps,
                                              List<Report> reports,
                                              int start,
                                              int end,
                                              Game game,
                                              Entity attacker,
                                              boolean physicalAttack) {
        int primaryTargetId = findEntityId(reports.get(start).text());
        if (primaryTargetId < 0 && physicalAttack) {
            primaryTargetId = findTargetByDisplayName(game, reports.get(start).text());
        }
        for (int i = start + 1; i < end; i++) {
            Report report = reports.get(i);
            DiceRevealStep.EventType type = eventType(report);
            if (type == null && physicalAttack && isDamageReport(report.messageId)
                  && attacker != null && reportSubject(report) == attacker.getId()
                  && attacker.getId() != primaryTargetId) {
                type = DiceRevealStep.EventType.PHYSICAL;
            }
            if (type != null) {
                StringBuilder eventText = new StringBuilder(cleanEventText(report.text()));
                RollValues roll = findRoll(reports, i, i + 1);
                int next = i + 1;
                Entity subject = resolveSubject(game, report, findEntity(game, primaryTargetId));
                while (shouldCombine(type) && next < end && eventType(reports.get(next)) == type
                      && sameSubject(reports.get(next), subject)) {
                    eventText.append("; ").append(cleanEventText(reports.get(next).text()));
                    if (roll == null) {
                        roll = findRoll(reports, next, next + 1);
                    }
                    next++;
                }
                boolean damageEvent = type == DiceRevealStep.EventType.FALL
                      || (type == DiceRevealStep.EventType.PHYSICAL && isDamageReport(report.messageId));
                if (damageEvent) {
                    while (next < end && eventType(reports.get(next)) == null) {
                        next++;
                    }
                }
                List<DiceRevealStep.DamageLocationChange> damage = subject == null || !damageEvent
                      ? List.of() : collectDamageDetails(subject, reports, i, next);
                steps.add(createEventStep(subject, type, eventText.toString(), roll, damage));
                i = next - 1;
            }
        }
    }

    private static int appendStandaloneEvent(List<DiceRevealStep> steps,
                                             List<Report> reports,
                                             int start,
                                             Game game,
                                             DiceRevealStep.EventType type) {
        StringBuilder text = new StringBuilder();
        RollValues roll = null;
        int next = start;
        Entity subject = resolveSubject(game, reports.get(start), null);
        do {
            Report report = reports.get(next);
            if (!text.isEmpty()) {
                text.append("; ");
            }
            text.append(cleanEventText(report.text()));
            if (roll == null) {
                roll = findRoll(reports, next, next + 1);
            }
            next++;
        } while (shouldCombine(type) && next < reports.size() && eventType(reports.get(next)) == type
              && sameSubject(reports.get(next), subject));
        int damageStart = next;
        if (type == DiceRevealStep.EventType.FALL) {
            while (next < reports.size() && eventType(reports.get(next)) == null
                  && findAttackEnd(reports, next - 1) != next) {
                next++;
            }
        }
        List<DiceRevealStep.DamageLocationChange> damage = subject == null || type != DiceRevealStep.EventType.FALL
              ? List.of() : collectDamageDetails(subject, reports, damageStart, next);
        steps.add(createEventStep(subject, type, text.toString(), roll, damage));
        return next;
    }

    private static Entity resolveSubject(Game game, Report report, Entity fallback) {
        Entity subject = findEntity(game, reportSubject(report));
        return subject == null ? fallback : subject;
    }

    private static int reportSubject(Report report) {
        int linkedId = findEntityId(report.text());
        if (linkedId >= 0) {
            return linkedId;
        }
        // The server-only transient subject becomes zero after network deserialization.
        return report.subject == 0 ? Entity.NONE : report.subject;
    }

    private static Entity findEntity(Game game, int id) {
        Entity entity = game.getEntity(id);
        return entity == null ? game.getEntityFromAllSources(id) : entity;
    }

    private static boolean sameSubject(Report report, Entity subject) {
        int subjectId = reportSubject(report);
        return subjectId == Entity.NONE || subject == null || subjectId == subject.getId();
    }

    private static boolean shouldCombine(DiceRevealStep.EventType type) {
        return type == DiceRevealStep.EventType.CRITICAL || type == DiceRevealStep.EventType.PSR;
    }

    private static DiceRevealStep createEventStep(Entity subject,
                                                   DiceRevealStep.EventType type,
                                                   String text,
                                                   RollValues roll,
                                                   List<DiceRevealStep.DamageLocationChange> damage) {
        String label = type.label();
        Matcher target = TARGET_NUMBER.matcher(text);
        return new DiceRevealStep(
              subject == null ? "" : subject.getDisplayName(),
              subject == null ? Entity.NONE : subject.getId(),
              label,
              target.find() ? Integer.parseInt(target.group(1)) : 0,
              roll == null ? 0 : roll.die1(),
              roll == null ? 0 : roll.die2(),
              text.toLowerCase(Locale.ROOT).contains("success"),
              subject == null ? "" : subject.getDisplayName(),
              "",
              subject == null ? Entity.NONE : subject.getId(),
              damage.stream().map(DiceRevealStep.DamageLocationChange::locationName).distinct().toList(),
              text,
              damage,
              List.of(),
              List.of(),
              DiceRevealStep.Kind.EVENT,
              label,
              text);
    }

    private static RollValues findRoll(List<Report> reports, int start, int end) {
        for (int i = start; i < end; i++) {
            Matcher matcher = ROLL_TOOLTIP.matcher(reports.get(i).text());
            if (matcher.find()) {
                return new RollValues(Integer.parseInt(matcher.group(1)),
                      matcher.group(2) == null ? 0 : Integer.parseInt(matcher.group(2)));
            }
        }
        return null;
    }

    private static String summarizeReports(List<Report> reports, int start, int end) {
        return cleanEventText(reports.subList(start, end).stream()
              .map(Report::text)
              .reduce((first, second) -> first + " " + second)
              .orElse(""));
    }

    private static String cleanEventText(String text) {
        return HTML_TAG.matcher(text.replaceAll("(?i)<br\\s*/?>", " "))
              .replaceAll(" ")
              .replace("&nbsp;", " ")
              .replace("&amp;", "&")
              .replaceAll("\\s+", " ")
              .trim();
    }

    private static DiceRevealStep.EventType eventType(Report report) {
        int messageId = report.messageId;
        String lowerText = report.text().toLowerCase(Locale.ROOT);
        if ((isDamageReport(messageId) || messageId == 6071) &&
              (lowerText.contains("critical hit") || lowerText.contains("through armor critical")
                    || TAC.matcher(lowerText).find())) {
            return DiceRevealStep.EventType.CRITICAL;
        }
        return switch (messageId) {
            case 2180, 2185, 2190, 2193, 2299, 2300, 2306, 2325, 4140 ->
                  DiceRevealStep.EventType.PSR;
            case 2205, 2310, 2315, 2335, 2350, 6270, 6275, 6280, 6285, 6290, 6295 ->
                  DiceRevealStep.EventType.FALL;
            case 3902, 6025, 6026, 6027, 6028, 6029, 6030, 6031, 6032, 6033, 5075, 5076, 5077, 6190, 6191 ->
                  DiceRevealStep.EventType.PILOT;
            case 6180, 6225, 6230, 6235, 6240, 6245, 6246, 6247, 6248, 6249, 6250, 6252, 6266,
                 6267, 6268, 6305, 6306, 6310, 6330, 6345, 6430 -> DiceRevealStep.EventType.CRITICAL;
            case 4105, 6071, 2400, 2412, 6365, 6390 -> DiceRevealStep.EventType.DESTROYED;
            case 5035, 5040, 5045, 5050, 5055, 5056, 5057, 5060, 5065, 5070, 5080, 5085, 5090 ->
                  DiceRevealStep.EventType.HEAT;
            case 4095, 4240 -> DiceRevealStep.EventType.PHYSICAL;
            case 6140, 6210, 6473, 3705, 3706, 3836 -> DiceRevealStep.EventType.DESTROYED;
            default -> null;
        };
    }

    private static String extractClusterSummary(List<Report> reports, int start, int end) {
        String hitSummary = "";
        String rollValue = "";
        for (int i = start; i < end; i++) {
            String text = stripHtml(reports.get(i).text()).replace("&nbsp;", " ");
            Matcher hitMatcher = CLUSTER_HIT.matcher(text);
            if (hitMatcher.find()) {
                String noun = hitMatcher.group(2).toLowerCase(Locale.ROOT);
                noun = noun.startsWith("missile") ? "missile(s)"
                      : noun.endsWith("s") ? noun : noun + "s";
                hitSummary = hitMatcher.group(1) + " " + noun + " hit";
            }
            Matcher rollMatcher = CLUSTER_ROLL.matcher(text);
            if (rollMatcher.find()) {
                rollValue = rollMatcher.group(1);
            }
        }
        if (hitSummary.isBlank()) {
            return rollValue.isBlank() ? "" : "roll " + rollValue;
        }
        return rollValue.isBlank() ? hitSummary : hitSummary + " (roll " + rollValue + ")";
    }

    private static int findAttackEnd(List<Report> reports, int start) {
        int end = start + 1;
        while (end < reports.size()) {
            int messageId = reports.get(end).messageId;
            if (messageId == 3900 || messageId == 3901
                  || messageId == 3115 || messageId == 3116 || messageId == 3100 || messageId == 3101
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

    private static List<DiceRevealStep.DamageLocationChange> collectDamageDetails(Entity target,
                                                                                 List<Report> reports,
                                                                                 int start,
                                                                                 int end) {
        List<DamageAccumulator> details = new ArrayList<>();
        DamageAccumulator current = null;
        for (int i = start; i < end; i++) {
            Report report = reports.get(i);
            String text = stripHtml(report.text()).replace("&nbsp;", " ");
            if (isSearchlightDestroyed(report)) {
                continue;
            }
            if (isDamageReport(report.messageId)) {
                int subjectId = reportSubject(report);
                if (subjectId != Entity.NONE && subjectId != target.getId()) {
                    current = null;
                    continue;
                }
                int location = findLocation(target, text);
                if (location == Entity.LOC_NONE) {
                    current = null;
                    continue;
                }
                current = new DamageAccumulator(location, isRearLocation(target, location, text));
                details.add(current);
                Matcher damageMatcher = DAMAGE_AMOUNT.matcher(text);
                if (damageMatcher.find()) {
                    int amount = Integer.parseInt(damageMatcher.group(1) != null
                          ? damageMatcher.group(1) : damageMatcher.group(2));
                    if (report.messageId == 6065) {
                        current.armorDamage = amount;
                    } else {
                        current.internalDamage = amount;
                    }
                }
                continue;
            }
            if (current == null) {
                continue;
            }
            Matcher armorRemaining = ARMOR_REMAINING.matcher(text);
            Matcher internalRemaining = INTERNAL_REMAINING.matcher(text);
            if (armorRemaining.find()) {
                current.armorAfter = Integer.parseInt(armorRemaining.group(1));
            } else if (report.messageId == 6090) {
                current.armorAfter = 0;
                current.destroyed = true;
            } else if (internalRemaining.find()) {
                current.internalAfter = Integer.parseInt(internalRemaining.group(1));
            } else {
                String lowerText = text.toLowerCase(Locale.ROOT);
                current.critical |= lowerText.contains("critical")
                      || report.messageId == 6115 || report.messageId == 6120;
                current.destroyed |= lowerText.contains("destroyed")
                      || report.messageId == 6115 || report.messageId == 6120;
            }
        }

        return details.stream()
              .map(detail -> new DiceRevealStep.DamageLocationChange(
                    detail.location,
                    target.getLocationName(detail.location),
                    detail.rear,
                    detail.armorDamage,
                    detail.internalDamage,
                    detail.critical,
                    detail.destroyed,
                    -1, detail.armorAfter, -1, detail.internalAfter))
              .toList();
    }

    private static boolean isDamageReport(int messageId) {
        return messageId == 6065 || messageId == 6070 || messageId == 4595 || messageId == 4588;
    }

    private static int findLocation(Entity target, String reportText) {
        String[] names = target.getLocationNames();
        String[] abbreviations = target.getLocationAbbreviations();
        if (names == null) {
            names = new String[0];
        }
        if (abbreviations == null) {
            abbreviations = new String[0];
        }
        int bestLocation = Entity.LOC_NONE;
        int bestMatchLength = 0;
        for (int location = 0; location < target.locations(); location++) {
            int rearMatchLength = target.hasRearArmor(location)
                  ? locationMatchLength(reportText, target.getLocationAbbr(location) + "R") : 0;
            if (rearMatchLength > bestMatchLength) {
                bestLocation = location;
                bestMatchLength = rearMatchLength;
            }
            String name = location < names.length ? names[location] : target.getLocationName(location);
            int matchLength = locationMatchLength(reportText, name);
            if (matchLength > bestMatchLength) {
                bestLocation = location;
                bestMatchLength = matchLength;
            }
            String abbreviation = location < abbreviations.length
                  ? abbreviations[location] : target.getLocationAbbr(location);
            matchLength = locationMatchLength(reportText, abbreviation);
            if (matchLength > bestMatchLength) {
                bestLocation = location;
                bestMatchLength = matchLength;
            }
            List<String> nameAliases = LOCATION_ALIASES.get(normalizeLocationTerm(name));
            List<String> abbreviationAliases = LOCATION_ALIASES.get(normalizeLocationTerm(abbreviation));
            int aliasMatchLength = Math.max(locationAliasMatchLength(reportText, nameAliases),
                  locationAliasMatchLength(reportText, abbreviationAliases));
            if (aliasMatchLength > bestMatchLength) {
                bestLocation = location;
                bestMatchLength = aliasMatchLength;
            }
        }
        return bestLocation;
    }

    private static int locationAliasMatchLength(String text, List<String> aliases) {
        return aliases == null ? 0
              : aliases.stream().mapToInt(alias -> locationMatchLength(text, alias)).max().orElse(0);
    }

    private static String normalizeLocationTerm(String term) {
        return term == null ? "" : term.toLowerCase(Locale.ROOT).replaceAll("[^\\p{Alnum}]", "");
    }

    private static boolean matchesLocation(String text, String locationName) {
        return locationMatchLength(text, locationName) > 0;
    }

    private static int locationMatchLength(String text, String locationName) {
        if (locationName == null || locationName.isBlank()) {
            return 0;
        }
        Pattern locationPattern = Pattern.compile("(?<![\\p{Alnum}])"
              + Pattern.quote(locationName) + "(?![\\p{Alnum}])", Pattern.CASE_INSENSITIVE);
        return locationPattern.matcher(text).find() ? locationName.length() : 0;
    }

    private static boolean isRearLocation(Entity target, int location, String text) {
        return target.hasRearArmor(location) && (text.toLowerCase(Locale.ROOT).contains("rear")
              || matchesLocation(text, target.getLocationAbbr(location) + "R"));
    }

    private static String damageSummary(List<DiceRevealStep.DamageLocationChange> details,
                                        List<String> hitLocations) {
        if (details.isEmpty()) {
            return String.join(", ", hitLocations);
        }
        List<String> summary = new ArrayList<>();
        for (DiceRevealStep.DamageLocationChange detail : details) {
            String location = detail.locationName() + (detail.rear() ? " (rear)" : "");
            if ((detail.armorDamage() + detail.internalDamage()) == 0) {
                summary.add(location);
            } else {
                summary.add(location + ": " + detail.armorDamage() + " armor, "
                      + detail.internalDamage() + " internal");
            }
            if (detail.critical()) {
                summary.set(summary.size() - 1, summary.getLast() + " (critical)");
            }
            if (detail.destroyed()) {
                summary.set(summary.size() - 1, summary.getLast() + " (destroyed)");
            }
        }
        return String.join(", ", summary);
    }

    private static void reconstructDamageChanges(List<DiceRevealStep> steps, Game game,
                                                  Map<Integer, TargetDamageState> baseline) {
        Map<Integer, TargetDamageState> states = new HashMap<>();
        for (DiceRevealStep step : steps) {
            Entity target = findEntity(game, step.targetUnitId());
            if (target != null) {
                states.computeIfAbsent(target.getId(), ignored -> baseline.containsKey(target.getId())
                      ? new TargetDamageState(baseline.get(target.getId())) : new TargetDamageState(target));
            }
        }
        // When the phase was already resolved before the controller was installed, seed one
        // baseline per location from the final values and the reported phase totals.
        for (DiceRevealStep step : steps) {
            TargetDamageState state = states.get(step.targetUnitId());
            if (state == null || baseline.containsKey(step.targetUnitId())) {
                continue;
            }
            for (DiceRevealStep.DamageLocationChange change : step.damageChanges()) {
                state.setArmor(change.location(), change.rear(),
                      Math.min(state.originalArmor(change.location(), change.rear()),
                            Math.max(0, state.armor(change.location(), change.rear())) + change.armorDamage()));
                state.setInternal(change.location(),
                      Math.min(state.originalInternal(change.location()),
                            Math.max(0, state.internal(change.location())) + change.internalDamage()));
            }
        }
        Map<Integer, TargetDamageState> fallbackArmor = new HashMap<>();
        states.forEach((id, state) -> {
            if (!baseline.containsKey(id)) {
                fallbackArmor.put(id, new TargetDamageState(state));
            }
        });
        for (DiceRevealStep step : steps) {
            TargetDamageState state = states.get(step.targetUnitId());
            TargetDamageState armorState = fallbackArmor.get(step.targetUnitId());
            if (armorState == null) {
                continue;
            }
            for (DiceRevealStep.DamageLocationChange change : step.damageChanges()) {
                int armorBefore = Math.max(0, armorState.armor(change.location(), change.rear()));
                int armorAfter = change.armorAfter() != UNKNOWN_DAMAGE_STATE
                      ? Math.min(armorBefore, change.armorAfter())
                      : Math.max(0, armorBefore - change.armorDamage());
                armorState.setArmor(change.location(), change.rear(), armorAfter);
                int rollover = armorAfter == 0
                      ? Math.max(0, change.armorDamage() - armorBefore) : 0;
                state.setInternal(change.location(), Math.min(state.originalInternal(change.location()),
                      Math.max(0, state.internal(change.location())) + rollover));
            }
        }
        for (int stepIndex = 0; stepIndex < steps.size(); stepIndex++) {
            DiceRevealStep step = steps.get(stepIndex);
            TargetDamageState state = states.get(step.targetUnitId());
            if (state == null) {
                continue;
            }
            List<DiceRevealStep.LocationState> beforeAttack = state.snapshot();
            List<DiceRevealStep.DamageLocationChange> reconstructed = new ArrayList<>();
            for (DiceRevealStep.DamageLocationChange change : step.damageChanges()) {
                int armorBefore = state.armor(change.location(), change.rear());
                int internalBefore = state.internal(change.location());
                int armorAfter = change.armorDamage() == 0 && change.armorAfter() == UNKNOWN_DAMAGE_STATE
                      ? armorBefore : change.armorAfter() != UNKNOWN_DAMAGE_STATE
                      ? Math.min(Math.max(0, armorBefore), change.armorAfter())
                      : Math.max(0, armorBefore - change.armorDamage());
                int rollover = armorAfter == 0
                      ? Math.max(0, change.armorDamage() - Math.max(0, armorBefore)) : 0;
                int internalDamage = change.internalDamage() + rollover;
                int internalAfter = internalDamage == 0 && change.internalAfter() == UNKNOWN_DAMAGE_STATE
                      ? internalBefore : change.internalAfter() != UNKNOWN_DAMAGE_STATE
                      ? Math.min(Math.max(0, internalBefore), change.internalAfter())
                      : Math.max(0, internalBefore - internalDamage);
                boolean destroyed = change.destroyed() && (armorAfter == 0 || internalAfter == 0);
                state.setArmor(change.location(), change.rear(), armorAfter);
                state.setInternal(change.location(), internalAfter);
                reconstructed.add(new DiceRevealStep.DamageLocationChange(
                      change.location(), change.locationName(), change.rear(),
                      Math.max(0, armorBefore - armorAfter), Math.max(0, internalBefore - internalAfter),
                      change.critical(), destroyed,
                      armorBefore, armorAfter, internalBefore, internalAfter));
            }
            List<DiceRevealStep.DamageLocationChange> reconstructedChanges = List.copyOf(reconstructed);
            steps.set(stepIndex, new DiceRevealStep(step.attackerName(), step.attackerUnitId(), step.actionName(),
                  step.targetNumber(), step.die1(), step.die2(), step.hit(), step.targetName(), step.clusterSummary(),
                  step.targetUnitId(), step.hitLocations(), damageSummary(reconstructedChanges, step.hitLocations()),
                  reconstructedChanges,
                  beforeAttack, state.snapshot(),
                  step.kind(), step.eventLabel(), step.eventText()));
        }
    }

    private record RollValues(int die1, int die2) {
    }

    private static final class DamageAccumulator {
        private final int location;
        private final boolean rear;
        private int armorDamage;
        private int internalDamage;
        private boolean critical;
        private boolean destroyed;
        private int armorAfter = UNKNOWN_DAMAGE_STATE;
        private int internalAfter = UNKNOWN_DAMAGE_STATE;

        private DamageAccumulator(int location, boolean rear) {
            this.location = location;
            this.rear = rear;
        }
    }

    static final class TargetDamageState {
        private final int[] armor;
        private final int[] rearArmor;
        private final int[] internal;
        private final int[] originalArmor;
        private final int[] originalRearArmor;
        private final int[] originalInternal;

        private TargetDamageState(Entity target) {
            int locations = target.locations();
            armor = new int[locations];
            rearArmor = new int[locations];
            internal = new int[locations];
            originalArmor = new int[locations];
            originalRearArmor = new int[locations];
            originalInternal = new int[locations];
            for (int location = 0; location < locations; location++) {
                armor[location] = target.getArmor(location);
                rearArmor[location] = target.getArmor(location, true);
                internal[location] = target.getInternal(location);
                originalArmor[location] = Math.max(0, target.getOArmor(location));
                originalRearArmor[location] = Math.max(0, target.getOArmor(location, true));
                originalInternal[location] = Math.max(0, target.getOInternal(location));
            }
        }

        private TargetDamageState(TargetDamageState source) {
            armor = source.armor.clone();
            rearArmor = source.rearArmor.clone();
            internal = source.internal.clone();
            originalArmor = source.originalArmor.clone();
            originalRearArmor = source.originalRearArmor.clone();
            originalInternal = source.originalInternal.clone();
        }

        private int armor(int location, boolean rear) {
            return (rear ? rearArmor : armor)[location];
        }

        private int originalArmor(int location, boolean rear) {
            return (rear ? originalRearArmor : originalArmor)[location];
        }

        private int internal(int location) {
            return internal[location];
        }

        private int originalInternal(int location) {
            return originalInternal[location];
        }

        private void setArmor(int location, boolean rear, int value) {
            (rear ? rearArmor : armor)[location] = value;
        }

        private void setInternal(int location, int value) {
            internal[location] = value;
        }

        private List<DiceRevealStep.LocationState> snapshot() {
            List<DiceRevealStep.LocationState> snapshot = new ArrayList<>(armor.length);
            for (int location = 0; location < armor.length; location++) {
                snapshot.add(new DiceRevealStep.LocationState(location, armor[location],
                      rearArmor[location], internal[location]));
            }
            return List.copyOf(snapshot);
        }
    }
}
