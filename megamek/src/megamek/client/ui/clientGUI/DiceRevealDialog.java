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

import java.awt.BasicStroke;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.GridLayout;
import java.awt.Image;
import java.awt.KeyEventDispatcher;
import java.awt.KeyboardFocusManager;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.Shape;
import java.awt.Window;
import java.awt.event.ActionEvent;
import java.awt.event.KeyEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.awt.geom.AffineTransform;
import java.awt.geom.Area;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import javax.imageio.ImageIO;
import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioInputStream;
import javax.sound.sampled.AudioSystem;
import javax.sound.sampled.Clip;
import javax.sound.sampled.DataLine;
import javax.sound.sampled.UnsupportedAudioFileException;
import javax.swing.AbstractAction;
import javax.swing.Action;
import javax.swing.BorderFactory;
import javax.swing.ImageIcon;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTextArea;
import javax.swing.KeyStroke;
import javax.swing.RootPaneContainer;
import javax.swing.SwingConstants;
import javax.swing.SwingUtilities;
import javax.swing.Timer;

import megamek.client.ui.Messages;
import megamek.client.ui.dialogs.unitDisplay.ArmorPanel;
import megamek.client.ui.tileset.TilesetManager;
import megamek.common.game.Game;
import megamek.common.units.Entity;
import megamek.logging.MMLogger;

/**
 * Non-modal presentation of one client-side combat roll.
 */
public final class DiceRevealDialog extends JDialog {
    private static final MMLogger logger = MMLogger.create(DiceRevealDialog.class);
    private static final int ANIMATION_MILLIS = 500;
    private static final int TIMER_MILLIS = 50;
    private static final String IMAGE_PATH = "/megamek/client/images/dice/die_%d.png";
    private static final String SOUND_PATH = "/megamek/client/sounds/dice/dice-roll.wav";

    private final ClientGUI clientGUI;
    private final Game game;
    private final Runnable advance;
    private final Runnable skipAll;
    private final DieView firstDie = new DieView();
    private final DieView secondDie = new DieView();
    private final JPanel dicePanel = new JPanel();
    private final UnitImageCard attackerCard = new UnitImageCard();
    private final UnitImageCard targetCard = new UnitImageCard();
    private final JLabel targetLabel = new JLabel();
    private final JLabel outcomeLabel = new JLabel(" ");
    private final JLabel progressLabel = new JLabel(" ", SwingConstants.CENTER);
    private final JTextArea damageSummaryArea = new JTextArea();
    private final JLabel instructionLabel = new JLabel(
          Messages.getString("DiceRevealDialog.revealRoll"), SwingConstants.CENTER);
    private final HitDiagramPanel hitDiagram;
    private final Timer animationTimer;
    private final JButton nextButton = new JButton(Messages.getString("DiceRevealDialog.nextButton"));
    private long animationStart;
    private int finalDie1;
    private int finalDie2;
    private DiceRevealStep currentStep;
    private java.util.List<DiceRevealStep> currentCard = java.util.List.of();
    private int substepIndex;
    private boolean landed;
    private Clip clip;
    private final KeyEventDispatcher keyEventDispatcher = this::dispatchKeyEvent;
    private boolean keyDispatcherInstalled;
    private javax.swing.JRootPane ownerRootPane;
    private Object previousOwnerSpaceBinding;
    private Object previousOwnerEnterBinding;
    private Object previousOwnerEscapeBinding;
    private Action previousOwnerSpaceAction;
    private Action previousOwnerEnterAction;
    private Action previousOwnerEscapeAction;

    public DiceRevealDialog(ClientGUI clientGUI, Game game, Runnable advance, Runnable skipAll) {
        this(clientGUI, game, advance, skipAll, null);
    }

    DiceRevealDialog(ClientGUI clientGUI, Game game, Runnable advance, Runnable skipAll, Dimension previousSize) {
        super(clientGUI.getFrame(), Messages.getString("DiceRevealDialog.title"), ModalityType.MODELESS);
        this.clientGUI = clientGUI;
        this.game = game;
        this.advance = advance;
        this.skipAll = skipAll;
        hitDiagram = new HitDiagramPanel(game);
        animationTimer = new Timer(TIMER_MILLIS, event -> animate());
        setDefaultCloseOperation(DO_NOTHING_ON_CLOSE);
        addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosing(WindowEvent event) {
                skipAll.run();
            }

            @Override
            public void windowClosed(WindowEvent event) {
                removeKeyEventDispatcher();
            }
        });
        setContentPane(createContent());
        getRootPane().setDefaultButton(nextButton);
        installKeyBindings();
        Rectangle available = getGraphicsConfiguration().getBounds();
        Window owner = getOwner();
        if (owner != null && owner.isShowing()) {
            available = available.intersection(owner.getBounds());
        }
        Dimension limit = new Dimension(Math.max(1, (int) (available.width * 0.9)),
              Math.max(1, (int) (available.height * 0.9)));
        Dimension minimum = boundedSize(new Dimension(960, 540), limit);
        setMinimumSize(minimum);
        setPreferredSize(previousSize == null ? boundedSize(new Dimension(1180, 610), limit) : previousSize);
        pack();
        setLocationRelativeTo(clientGUI.getFrame());
    }

    static Dimension boundedSize(Dimension size, Dimension limit) {
        return new Dimension(Math.min(size.width, limit.width), Math.min(size.height, limit.height));
    }

    public void showCard(java.util.List<DiceRevealStep> card, int index, int total) {
        currentCard = java.util.List.copyOf(card);
        substepIndex = 0;
        showStep(currentCard.getFirst(), index, total);
    }

    private void showStep(DiceRevealStep step, int index, int total) {
        stopAnimation();
        currentStep = step;
        boolean hasRoll = step.hasRoll();
        boolean eventStep = step.kind() == DiceRevealStep.Kind.EVENT;
        progressLabel.setText(Messages.getString("DiceRevealDialog.progress", index, total));
        targetLabel.setText(eventStep ? step.eventLabel() + (hasTargetNumber(step)
              ? "  •  " + Messages.getString("DiceRevealDialog.targetNumber", step.targetNumber()) : "")
              : (step.eventLabel().equals("[PHYSICAL]") ? "[PHYSICAL]  •  " : "")
                    + Messages.getString("DiceRevealDialog.targetNumber", step.targetNumber()));
        boolean checkCard = isCheckCard();
        targetLabel.setOpaque(false);
        targetLabel.setBorder(null);
        targetLabel.setForeground(new Color(0xF2F2F2));
        outcomeLabel.setText(" ");
        outcomeLabel.setVisible(eventStep);
        instructionLabel.setText(hasRoll ? Messages.getString("DiceRevealDialog.revealRoll")
              : Messages.getString("DiceRevealDialog.nextRoll"));
        finalDie1 = step.die1();
        finalDie2 = step.die2();
        landed = !hasRoll;
        dicePanel.setVisible(hasRoll);
        firstDie.setVisible(hasRoll);
        secondDie.setVisible(step.hasSecondDie());
        firstDie.setFace(randomFace(0));
        secondDie.setFace(randomFace(firstDie.face()));
        setDiceOutcome(null);

        Entity attacker = game.getEntityFromAllSources(step.attackerUnitId());
        Entity target = game.getEntityFromAllSources(step.targetUnitId());
        TilesetManager tilesetManager = clientGUI.getTilesetManager();
        attackerCard.setUnit(step.attackerName(), eventStep && step.actionName().equals(step.eventLabel())
              ? "" : step.actionName(),
              imageFor(tilesetManager, attacker));
        targetCard.setUnit(eventStep || target == null ? "" : target.getShortName(),
              "", eventStep ? null : imageFor(tilesetManager, target));
        targetCard.setVisible(!eventStep && target != null);
        damageSummaryArea.setText("");
        hitDiagram.displayTarget(target, step,
              (eventStep || step.hit()) ? step.damageChanges() : java.util.List.of());
        if (hasRoll) {
            playRollSound();
            animationStart = System.nanoTime();
            animationTimer.start();
        } else if (eventStep) {
            if (checkCard) {
                showCheckOutcome(step);
            } else {
                outcomeLabel.setText(formatHeadline(step.eventText()));
                outcomeLabel.setForeground(eventColor(step));
            }
            updateDamageSummary(step);
            hitDiagram.revealLocations();
        }
        if (!hasRoll) {
            flushTextSubsteps();
        }
        SwingUtilities.invokeLater(nextButton::requestFocusInWindow);
    }

    private void showSubstep(DiceRevealStep step) {
        stopAnimation();
        currentStep = step;
        boolean animateRoll = step.hasRoll() && !locksWeaponDice(step);
        if (locksWeaponDice(step)) {
            DiceRevealStep attack = currentCard.getFirst();
            firstDie.setFace(attack.die1());
            secondDie.setFace(attack.die2());
            dicePanel.setVisible(true);
            firstDie.setVisible(true);
            secondDie.setVisible(attack.hasSecondDie());
            setDiceOutcome(attack.hit());
            targetLabel.setText(Messages.getString("DiceRevealDialog.targetNumber", attack.targetNumber()));
        }
        if (animateRoll) {
            hitDiagram.clearLocations();
            setDiceOutcome(null);
            if (isCheckCard()) {
                outcomeLabel.setText(" ");
                String title = switch (step.eventLabel()) {
                    case "[PSR]" -> Messages.getString("DiceRevealDialog.pilotingCheck");
                    case "[PILOT]" -> Messages.getString("DiceRevealDialog.consciousnessCheck");
                    default -> currentCard.getFirst().actionName();
                };
                Entity unit = game.getEntityFromAllSources(step.attackerUnitId());
                attackerCard.setUnit(step.attackerName(), title, imageFor(clientGUI.getTilesetManager(), unit));
                if (unit != null && (hitDiagram.target == null || unit.getId() != hitDiagram.target.getId())) {
                    hitDiagram.displayTarget(unit, step, java.util.List.of());
                }
                targetLabel.setText(title + (hasTargetNumber(step)
                      ? "  •  " + Messages.getString("DiceRevealDialog.targetNumber", step.targetNumber()) : ""));
            } else {
                targetLabel.setText(hasTargetNumber(step)
                      ? (step.eventLabel().equals("[PHYSICAL]")
                            && !currentCard.getFirst().eventLabel().equals("[PHYSICAL]")
                                  ? "" : step.eventLabel() + "  •  ")
                      + Messages.getString("DiceRevealDialog.targetNumber",
                      step.targetNumber())
                      : Messages.getString("DiceRevealDialog.targetNumber", currentCard.getFirst().targetNumber()));
            }
        }
        finalDie1 = step.die1();
        finalDie2 = step.die2();
        landed = !animateRoll;
        if (animateRoll) {
            dicePanel.setVisible(true);
            firstDie.setVisible(true);
            secondDie.setVisible(step.hasSecondDie());
        }
        if (!step.damageChanges().isEmpty()) {
            Entity target = game.getEntityFromAllSources(step.targetUnitId());
            hitDiagram.displayTarget(target, step, step.damageChanges(), true);
        }
        if (animateRoll) {
            firstDie.setFace(randomFace(0));
            secondDie.setFace(randomFace(firstDie.face()));
            instructionLabel.setText(Messages.getString("DiceRevealDialog.revealRoll"));
            playRollSound();
            animationStart = System.nanoTime();
            animationTimer.start();
        } else {
            finishSubstep();
        }
    }

    private void flushTextSubsteps() {
        while (substepIndex + 1 < currentCard.size()
              && (!currentCard.get(substepIndex + 1).hasRoll() || locksWeaponDice(currentCard.get(substepIndex + 1)))) {
            showSubstep(currentCard.get(++substepIndex));
        }
    }

    private boolean locksWeaponDice(DiceRevealStep step) {
        DiceRevealStep attack = currentCard.getFirst();
        String text = step.eventText().toLowerCase(Locale.ROOT);
        return attack.kind() == DiceRevealStep.Kind.ATTACK && attack.eventLabel().isEmpty()
              && (step.eventLabel().equals("[CRIT]") || step.eventLabel().equals("[DESTROYED]")
                    || step.eventLabel().equals("[PHYSICAL]") && (!step.hasRoll()
                          || !step.damageChanges().isEmpty() || text.contains("cluster")));
    }

    private void finishSubstep() {
        if (isCheckCard() && currentStep.hasRoll()) {
            showCheckOutcome(currentStep);
        }
        String previous = damageSummaryArea.getText();
        updateDamageSummary(currentStep);
        String details = damageSummaryArea.getText();
        String event = currentStep.eventText();
        if (!event.isBlank() && !event.equals(details)) {
            details = event + (details.isBlank() ? "" : "\n" + details);
        }
        if (!details.isBlank() && currentStep.targetUnitId() != currentCard.getFirst().targetUnitId()
              && !currentStep.targetName().isBlank()) {
            details = currentStep.targetName() + ": " + details;
        }
        damageSummaryArea.setText(previous + (previous.isBlank() || details.isBlank() ? "" : "\n") + details);
        damageSummaryArea.setCaretPosition(damageSummaryArea.getDocument().getLength());
        if (!currentStep.damageChanges().isEmpty()) {
            hitDiagram.revealLocations();
        }
        instructionLabel.setText(Messages.getString("DiceRevealDialog.nextRoll"));
    }

    private boolean isCheckCard() {
        String title = currentCard.getFirst().actionName();
        return Messages.getString("DiceRevealDialog.pilotingCheck").equals(title)
              || Messages.getString("DiceRevealDialog.consciousnessCheck").equals(title);
    }

    private JPanel createContent() {
        JPanel content = new JPanel(new BorderLayout(12, 12));
        content.setBorder(BorderFactory.createEmptyBorder(12, 12, 12, 12));
        JPanel rollPanel = new JPanel(new BorderLayout(8, 12));
        JPanel unitDiceRow = new JPanel(new GridBagLayout());
        unitDiceRow.setBorder(BorderFactory.createCompoundBorder(
              BorderFactory.createLineBorder(new Color(0x555E68)),
              BorderFactory.createEmptyBorder(6, 6, 6, 6)));
        GridBagConstraints unitConstraints = new GridBagConstraints();
        unitConstraints.weightx = 1;
        unitConstraints.fill = GridBagConstraints.BOTH;
        unitDiceRow.add(attackerCard, unitConstraints);
        dicePanel.add(firstDie);
        dicePanel.add(secondDie);
        JPanel diceColumn = new JPanel(new BorderLayout());
        diceColumn.add(dicePanel, BorderLayout.CENTER);
        targetLabel.setFont(targetLabel.getFont().deriveFont(Font.BOLD, 18f));
        targetLabel.setHorizontalAlignment(SwingConstants.CENTER);
        diceColumn.add(targetLabel, BorderLayout.SOUTH);
        unitDiceRow.add(diceColumn, unitConstraints);
        unitDiceRow.add(targetCard, unitConstraints);
        JPanel header = new JPanel(new BorderLayout());
        header.add(progressLabel, BorderLayout.NORTH);
        header.add(unitDiceRow, BorderLayout.CENTER);
        rollPanel.add(header, BorderLayout.NORTH);

        JPanel result = new JPanel(new BorderLayout(4, 8));
        JPanel headline = new JPanel(new GridLayout(0, 1, 2, 2));
        outcomeLabel.setFont(outcomeLabel.getFont().deriveFont(Font.BOLD, 24f));
        outcomeLabel.setHorizontalAlignment(SwingConstants.CENTER);
        headline.add(outcomeLabel);
        JPanel headlineBlock = new JPanel(new BorderLayout(0, 3));
        headlineBlock.add(headline, BorderLayout.NORTH);
        result.add(headlineBlock, BorderLayout.NORTH);
        damageSummaryArea.setEditable(false);
        damageSummaryArea.setLineWrap(true);
        damageSummaryArea.setWrapStyleWord(true);
        damageSummaryArea.setBackground(new Color(0x171B21));
        damageSummaryArea.setForeground(Color.WHITE);
        damageSummaryArea.setFont(damageSummaryArea.getFont().deriveFont(14f));
        damageSummaryArea.setBorder(BorderFactory.createEmptyBorder(8, 10, 8, 10));
        JScrollPane damageScroll = new JScrollPane(damageSummaryArea);
        damageScroll.setVerticalScrollBarPolicy(JScrollPane.VERTICAL_SCROLLBAR_AS_NEEDED);
        damageScroll.setPreferredSize(new Dimension(450, 110));
        result.add(damageScroll, BorderLayout.CENTER);
        result.add(instructionLabel, BorderLayout.SOUTH);
        rollPanel.add(result, BorderLayout.CENTER);

        hitDiagram.setBorder(BorderFactory.createTitledBorder(Messages.getString("DiceRevealDialog.targetDamage")));
        hitDiagram.setPreferredSize(new Dimension(410, 540));
        content.setPreferredSize(new Dimension(1040, 650));
        content.add(rollPanel, BorderLayout.CENTER);
        content.add(hitDiagram, BorderLayout.EAST);

        nextButton.addActionListener(event -> handleNextAction());
        JButton skipButton = new JButton(Messages.getString("DiceRevealDialog.skipAll"));
        skipButton.setFocusable(false);
        skipButton.addActionListener(event -> skipAll.run());
        JPanel controls = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
        controls.add(nextButton);
        controls.add(skipButton);
        content.add(controls, BorderLayout.SOUTH);
        return content;
    }

    private static Image imageFor(TilesetManager tilesetManager, Entity entity) {
        return (tilesetManager == null || entity == null) ? null : tilesetManager.iconFor(entity);
    }

    private void updateDamageSummary(DiceRevealStep step) {
        if (step.kind() == DiceRevealStep.Kind.EVENT && step.damageChanges().isEmpty()) {
            damageSummaryArea.setText(step.eventText());
            damageSummaryArea.setCaretPosition(0);
            return;
        }
        if (step.kind() == DiceRevealStep.Kind.ATTACK && !step.hit()) {
            damageSummaryArea.setText("");
            return;
        }
        if (step.damageChanges().isEmpty()) {
            String summary = step.clusterResultLine().isBlank() ? "" : "• " + step.clusterResultLine();
            if (!step.damageSummary().isBlank()) {
                summary += (summary.isEmpty() ? "" : "\n") + "• " + step.damageSummary();
            }
            damageSummaryArea.setText(summary);
            return;
        }
        StringBuilder summary = new StringBuilder();
        for (DiceRevealStep.DamageLocationChange change : step.damageChanges()) {
            if (!summary.isEmpty()) {
                summary.append('\n');
            }
            summary.append("• ").append(change.locationName());
            if (change.rear()) {
                summary.append(" (rear)");
            }
            summary.append(": ");
            if (change.armorDamage() > 0) {
                summary.append('-').append(change.armorDamage()).append(' ')
                      .append(Messages.getString("DiceRevealDialog.armor"))
                      .append(" (").append(change.armorBefore()).append(" → ")
                      .append(change.armorAfter()).append(')');
            }
            if (change.internalDamage() > 0) {
                if (change.armorDamage() > 0) {
                    summary.append(", ");
                }
                summary.append('-').append(change.internalDamage()).append(' ')
                      .append(Messages.getString("DiceRevealDialog.internal"))
                      .append(" (").append(change.internalBefore()).append(" → ")
                      .append(change.internalAfter()).append(')');
            }
            if (change.critical()) {
                summary.append(" [").append(Messages.getString("DiceRevealDialog.critical")).append(']');
            }
            if (change.destroyed()) {
                summary.append(" [").append(Messages.getString("DiceRevealDialog.destroyed")).append(']');
            }
        }
        if (!step.clusterResultLine().isBlank()) {
            summary.insert(0, "• " + step.clusterResultLine() + '\n');
        }
        damageSummaryArea.setText(summary.toString());
        damageSummaryArea.setCaretPosition(0);
    }

    private void installKeyBindings() {
        AbstractAction nextAction = new AbstractAction() {
            @Override
            public void actionPerformed(ActionEvent event) {
                handleNextAction();
            }
        };
        AbstractAction skipAction = new AbstractAction() {
            @Override
            public void actionPerformed(ActionEvent event) {
                skipAll.run();
            }
        };
        bindKey(getRootPane(), "SPACE", "diceRevealSpace", nextAction);
        bindKey(getRootPane(), "ENTER", "diceRevealEnter", nextAction);
        bindKey(getRootPane(), "ESCAPE", "diceRevealSkip", skipAction);
        if (getOwner() instanceof RootPaneContainer rootPaneContainer) {
            ownerRootPane = rootPaneContainer.getRootPane();
            previousOwnerSpaceBinding = ownerRootPane.getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW)
                  .get(KeyStroke.getKeyStroke("SPACE"));
            previousOwnerEnterBinding = ownerRootPane.getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW)
                  .get(KeyStroke.getKeyStroke("ENTER"));
            previousOwnerEscapeBinding = ownerRootPane.getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW)
                  .get(KeyStroke.getKeyStroke("ESCAPE"));
            previousOwnerSpaceAction = ownerRootPane.getActionMap().get("diceRevealSpace");
            previousOwnerEnterAction = ownerRootPane.getActionMap().get("diceRevealEnter");
            previousOwnerEscapeAction = ownerRootPane.getActionMap().get("diceRevealSkip");
            bindKey(ownerRootPane, "SPACE", "diceRevealSpace", nextAction);
            bindKey(ownerRootPane, "ENTER", "diceRevealEnter", nextAction);
            bindKey(ownerRootPane, "ESCAPE", "diceRevealSkip", skipAction);
        }
    }

    private void handleNextAction() {
        if (landed) {
            if (substepIndex + 1 < currentCard.size()) {
                showSubstep(currentCard.get(++substepIndex));
            } else {
                advance.run();
            }
        } else {
            landRoll();
        }
    }

    private boolean dispatchKeyEvent(KeyEvent keyEvent) {
        if (keyEvent.getID() != KeyEvent.KEY_PRESSED || !isVisible()) {
            return false;
        }
        if ((keyEvent.getKeyCode() != KeyEvent.VK_SPACE)
              && (keyEvent.getKeyCode() != KeyEvent.VK_ENTER)
              && (keyEvent.getKeyCode() != KeyEvent.VK_ESCAPE)) {
            return false;
        }
        if (!(keyEvent.getSource() instanceof Component source)) {
            return false;
        }
        Window focusedWindow = SwingUtilities.getWindowAncestor(source);
        if ((focusedWindow != this) && (focusedWindow != getOwner())) {
            return false;
        }
        if (keyEvent.getKeyCode() == KeyEvent.VK_ESCAPE) {
            skipAll.run();
        } else {
            handleNextAction();
        }
        keyEvent.consume();
        return true;
    }

    private void addKeyEventDispatcher() {
        if (!keyDispatcherInstalled) {
            KeyboardFocusManager.getCurrentKeyboardFocusManager().addKeyEventDispatcher(keyEventDispatcher);
            keyDispatcherInstalled = true;
        }
    }

    private void removeKeyEventDispatcher() {
        if (keyDispatcherInstalled) {
            KeyboardFocusManager.getCurrentKeyboardFocusManager().removeKeyEventDispatcher(keyEventDispatcher);
            keyDispatcherInstalled = false;
        }
    }

    private static void bindKey(javax.swing.JRootPane rootPane,
                                String keyStroke,
                                String actionName,
                                AbstractAction action) {
        rootPane.getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW).put(KeyStroke.getKeyStroke(keyStroke), actionName);
        rootPane.getActionMap().put(actionName, action);
    }

    private void restoreOwnerKeyBindings() {
        if (ownerRootPane == null) {
            return;
        }
        restoreOwnerBinding("SPACE", "diceRevealSpace", previousOwnerSpaceBinding, previousOwnerSpaceAction);
        restoreOwnerBinding("ENTER", "diceRevealEnter", previousOwnerEnterBinding, previousOwnerEnterAction);
        restoreOwnerBinding("ESCAPE", "diceRevealSkip", previousOwnerEscapeBinding, previousOwnerEscapeAction);
        ownerRootPane = null;
    }

    private void restoreOwnerBinding(String keyStroke, String actionName, Object previousBinding, Action previousAction) {
        KeyStroke key = KeyStroke.getKeyStroke(keyStroke);
        if (previousBinding == null) {
            ownerRootPane.getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW).remove(key);
        } else {
            ownerRootPane.getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW).put(key, previousBinding);
        }
        if (previousAction == null) {
            ownerRootPane.getActionMap().remove(actionName);
        } else {
            ownerRootPane.getActionMap().put(actionName, previousAction);
        }
    }

    private void animate() {
        if (System.nanoTime() - animationStart >= ANIMATION_MILLIS * 1_000_000L) {
            landRoll();
            return;
        }
        int previousFirst = firstDie.face();
        int nextFirst = randomFace(previousFirst);
        int previousSecond = secondDie.face();
        int nextSecond = randomFace(previousSecond);
        if (nextFirst == previousFirst && nextSecond == previousSecond) {
            nextSecond = randomFace(previousSecond);
        }
        firstDie.setFace(nextFirst);
        secondDie.setFace(nextSecond);
    }

    private void landRoll() {
        if (landed) {
            return;
        }
        animationTimer.stop();
        firstDie.setFace(finalDie1);
        secondDie.setFace(finalDie2);
        landed = true;
        if (currentStep != null) {
            setDiceOutcome(currentStep.kind() == DiceRevealStep.Kind.ATTACK
                  ? currentStep.hit() : checkPassed(currentStep));
        }
        instructionLabel.setText(Messages.getString("DiceRevealDialog.nextRoll"));
        if (currentStep != null) {
            if (substepIndex > 0) {
                finishSubstep();
            } else {
                if (isCheckCard()) {
                    showCheckOutcome(currentStep);
                } else if (currentStep.kind() == DiceRevealStep.Kind.EVENT) {
                    outcomeLabel.setText(formatHeadline(currentStep.combatHeadline()));
                    outcomeLabel.setForeground(eventColor(currentStep));
                }
                updateDamageSummary(currentStep);
                hitDiagram.revealLocations();
            }
            flushTextSubsteps();
        }
    }

    private static Color eventColor(DiceRevealStep step) {
        return switch (step.eventLabel()) {
            case "[CRIT]", "[DESTROYED]" -> new Color(0xA52A2A);
            case "[PSR]", "[FALL]" -> new Color(0x8B5A00);
            case "[HEAT]" -> new Color(0xB64A16);
            default -> new Color(0x315A78);
        };
    }

    private static String formatHeadline(String headline) {
        String escaped = headline.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
        return "<html><div style='width: 520px; text-align: center;'>" + escaped + "</div></html>";
    }

    private static boolean hasTargetNumber(DiceRevealStep step) {
        return step.kind() == DiceRevealStep.Kind.ATTACK || step.targetNumber() != 0
              || step.eventText().matches("(?is).*\\bneeds\\s+(?:a\\s+)?[+-]?\\d+.*");
    }

    private static Boolean checkPassed(DiceRevealStep step) {
        String text = step.eventText().toLowerCase(Locale.ROOT);
        return text.matches("(?s).*\\b(fails?|failed|failure|falls?|unconscious|blacks out|misses|missed)\\b.*") ? false
              : text.matches("(?s).*\\b(success|successful|succeeds?|passes?|passed|hits|avoids)\\b.*") ? true
              : hasTargetNumber(step) && step.hasRoll() ? step.die1() + step.die2() >= step.targetNumber() : null;
    }

    private void showCheckOutcome(DiceRevealStep step) {
        String title = switch (step.eventLabel()) {
            case "[PSR]" -> Messages.getString("DiceRevealDialog.pilotingCheck");
            case "[PILOT]" -> Messages.getString("DiceRevealDialog.consciousnessCheck");
            default -> currentCard.getFirst().actionName();
        };
        Boolean passed = checkPassed(step);
        String key = passed == null ? "DiceRevealDialog.checkResult"
              : passed ? "DiceRevealDialog.checkPassed" : "DiceRevealDialog.checkFailed";
        outcomeLabel.setText(formatHeadline(Messages.getString(key, step.attackerName(), title)));
        outcomeLabel.setForeground(passed == null ? new Color(0xF0F0F0)
              : passed ? new Color(0x3DD68C) : new Color(0xFF6B6B));
    }

    private void setDiceOutcome(Boolean passed) {
        firstDie.setOutcome(passed);
        secondDie.setOutcome(passed);
    }

    private void stopAnimation() {
        animationTimer.stop();
        closeClip();
    }

    private void closeClip() {
        if (clip != null) {
            Clip previousClip = clip;
            clip = null;
            if (previousClip.isRunning()) {
                previousClip.stop();
            }
            previousClip.close();
        }
    }

    private void playRollSound() {
        closeClip();
        int masterVolume = GUIPreferences.getInstance().getMasterVolume();
        if (masterVolume == 0) {
            return;
        }

        try {
            byte[] soundBytes;
            try (InputStream stream = DiceRevealDialog.class.getResourceAsStream(SOUND_PATH)) {
                if (stream == null) {
                    logger.error("Dice Reveal sound resource is missing: {}", SOUND_PATH);
                    return;
                }
                soundBytes = stream.readAllBytes();
            }
            logger.info("Initialized Dice Reveal sound resource {} ({} bytes)", SOUND_PATH, soundBytes.length);

            try (AudioInputStream audioStream = AudioSystem.getAudioInputStream(
                  new ByteArrayInputStream(soundBytes))) {
                AudioFormat format = audioStream.getFormat();
                if (!AudioFormat.Encoding.PCM_SIGNED.equals(format.getEncoding())
                      || format.getSampleSizeInBits() != 16
                      || format.getSampleRate() != 44_100
                      || (format.getChannels() != 1 && format.getChannels() != 2)
                      || format.isBigEndian()) {
                    throw new UnsupportedAudioFileException(
                          "Dice Reveal sound must be little-endian 16-bit PCM at 44.1 kHz");
                }
                byte[] pcmBytes = scalePcm16(audioStream.readAllBytes(), masterVolume);
                Clip newClip = (Clip) AudioSystem.getLine(new DataLine.Info(Clip.class, format));
                try (AudioInputStream playbackStream = new AudioInputStream(
                      new ByteArrayInputStream(pcmBytes), format, pcmBytes.length / format.getFrameSize())) {
                    newClip.open(playbackStream);
                } catch (Exception exception) {
                    newClip.close();
                    throw exception;
                }
                clip = newClip;
                clip.start();
                logger.info("Playing Dice Reveal sound at Master Volume {}%", masterVolume);
            }
        } catch (Exception exception) {
            logger.warn(exception, "Unable to play the Dice Reveal roll sound");
        }
    }

    private static byte[] scalePcm16(byte[] pcmBytes, int masterVolume) {
        byte[] scaled = pcmBytes.clone();
        double volume = Math.max(1, Math.min(100, masterVolume)) / 100.0;
        for (int i = 0; i + 1 < scaled.length; i += 2) {
            short sample = (short) ((scaled[i + 1] << 8) | (scaled[i] & 0xFF));
            int adjusted = (int) Math.round(sample * volume);
            adjusted = Math.max(Short.MIN_VALUE, Math.min(Short.MAX_VALUE, adjusted));
            scaled[i] = (byte) adjusted;
            scaled[i + 1] = (byte) (adjusted >>> 8);
        }
        return scaled;
    }

    private static int randomFace(int differentFrom) {
        int face;
        do {
            face = 1 + (int) (Math.random() * 6);
        } while (face == differentFrom);
        return face;
    }

    @Override
    public void dispose() {
        stopAnimation();
        removeKeyEventDispatcher();
        restoreOwnerKeyBindings();
        super.dispose();
    }

    @Override
    public void setVisible(boolean visible) {
        if (visible) {
            addKeyEventDispatcher();
        } else {
            removeKeyEventDispatcher();
        }
        super.setVisible(visible);
        if (visible) {
            SwingUtilities.invokeLater(nextButton::requestFocusInWindow);
        }
    }

    private static final class UnitImageCard extends JPanel {
        private final JLabel imageLabel = new JLabel("", SwingConstants.CENTER);
        private final JLabel fallbackLabel = new JLabel("", SwingConstants.CENTER);
        private final JPanel visual = new JPanel(new java.awt.CardLayout());
        private final JLabel nameLabel = new JLabel("", SwingConstants.CENTER);
        private final JLabel subtitleLabel = new JLabel("", SwingConstants.CENTER);

        private UnitImageCard() {
            super(new BorderLayout(4, 4));
            setPreferredSize(new Dimension(180, 160));
            imageLabel.setPreferredSize(new Dimension(130, 100));
            fallbackLabel.setOpaque(true);
            fallbackLabel.setBorder(BorderFactory.createCompoundBorder(
                  BorderFactory.createLineBorder(new Color(0x9AA3AD)),
                  BorderFactory.createEmptyBorder(10, 12, 10, 12)));
            visual.add(imageLabel, "image");
            visual.add(fallbackLabel, "fallback");
            add(visual, BorderLayout.CENTER);

            JPanel captions = new JPanel(new GridLayout(0, 1, 0, 2));
            nameLabel.setFont(nameLabel.getFont().deriveFont(Font.BOLD));
            captions.add(nameLabel);
            captions.add(subtitleLabel);
            add(captions, BorderLayout.SOUTH);
        }

        private void setUnit(String name, String subtitle, Image image) {
            fallbackLabel.setText(name);
            nameLabel.setText(image == null ? "" : name);
            subtitleLabel.setText(subtitle);
            if (image == null) {
                ((java.awt.CardLayout) visual.getLayout()).show(visual, "fallback");
            } else {
                Image scaled = image.getScaledInstance(120, 100, Image.SCALE_SMOOTH);
                imageLabel.setIcon(new ImageIcon(scaled));
                ((java.awt.CardLayout) visual.getLayout()).show(visual, "image");
            }
        }
    }

    static final class DieView extends JPanel {
        private int face = 1;
        private Boolean outcome;
        private final Map<Integer, BufferedImage> images = new HashMap<>();

        private DieView() {
            setPreferredSize(new Dimension(92, 92));
            setOpaque(false);
            for (int value = 1; value <= 6; value++) {
                try (var stream = DiceRevealDialog.class.getResourceAsStream(IMAGE_PATH.formatted(value))) {
                    if (stream != null) {
                        BufferedImage image = ImageIO.read(stream);
                        if (image != null) {
                            images.put(value, image);
                        }
                    }
                } catch (IOException ignored) {
                    // Draw a Java2D face if a placeholder or custom face cannot be loaded.
                }
            }
        }

        int face() {
            return face;
        }

        Boolean outcome() {
            return outcome;
        }

        private void setFace(int face) {
            this.face = face;
            repaint();
        }

        private void setOutcome(Boolean outcome) {
            this.outcome = outcome;
            repaint();
        }

        @Override
        public void paintComponent(Graphics graphics) {
            super.paintComponent(graphics);
            BufferedImage image = images.get(face);
            if (image != null) {
                graphics.drawImage(image, 0, 0, getWidth(), getHeight(), null);
                if (outcome != null) {
                    Graphics2D tint = (Graphics2D) graphics.create();
                    tint.setColor(outcome ? new Color(61, 214, 140, 55) : new Color(255, 107, 107, 55));
                    tint.fillRoundRect(4, 4, getWidth() - 8, getHeight() - 8, 16, 16);
                    tint.dispose();
                }
                return;
            }
            Graphics2D g = (Graphics2D) graphics.create();
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            int size = Math.min(getWidth(), getHeight()) - 8;
            int x = (getWidth() - size) / 2;
            int y = (getHeight() - size) / 2;
            g.setColor(new Color(0xF5F5F3));
            g.fillRoundRect(x, y, size, size, 16, 16);
            if (outcome != null) {
                g.setColor(outcome ? new Color(61, 214, 140, 55) : new Color(255, 107, 107, 55));
                g.fillRoundRect(x, y, size, size, 16, 16);
            }
            g.setColor(new Color(0x363C46));
            g.setStroke(new BasicStroke(3f));
            g.drawRoundRect(x, y, size, size, 16, 16);
            int left = x + size / 4;
            int middleX = x + size / 2;
            int right = x + 3 * size / 4;
            int top = y + size / 4;
            int middleY = y + size / 2;
            int bottom = y + 3 * size / 4;
            int[][] positions = {
                  {},
                  { middleX, middleY },
                  { left, top, right, bottom },
                  { left, top, middleX, middleY, right, bottom },
                  { left, top, right, top, left, bottom, right, bottom },
                  { left, top, right, top, middleX, middleY, left, bottom, right, bottom },
                  { left, top, right, top, left, middleY, right, middleY, left, bottom, right, bottom }
            };
            g.setColor(new Color(0x272D36));
            for (int i = 0; i < positions[face].length; i += 2) {
                g.fillOval(positions[face][i] - 5, positions[face][i + 1] - 5, 10, 10);
            }
            g.dispose();
        }
    }

    static Map<BadgeLocation, BadgeDamage> aggregateBadgeDamage(
          java.util.List<DiceRevealStep.DamageLocationChange> changes) {
        Map<BadgeLocation, BadgeDamage> result = new LinkedHashMap<>();
        for (DiceRevealStep.DamageLocationChange change : changes) {
            if (change.armorDamage() > 0 || (change.critical() && change.internalDamage() == 0)) {
                addBadgeDamage(result, new BadgeLocation(change.location(), change.rear(), false),
                      change.armorDamage(), change.critical());
            }
            if (change.internalDamage() > 0) {
                addBadgeDamage(result, new BadgeLocation(change.location(), false, true),
                      change.internalDamage(), change.critical());
            }
        }
        return result;
    }

    private static void addBadgeDamage(Map<BadgeLocation, BadgeDamage> result, BadgeLocation location,
          int damage, boolean critical) {
        BadgeDamage previous = result.getOrDefault(location, new BadgeDamage(0, false));
        result.put(location, new BadgeDamage(previous.amount() + damage, previous.critical() || critical));
    }

    static String badgeLabel(BadgeDamage damage) {
        return damage.amount() > 0 ? "-" + damage.amount() : "CRIT";
    }

    record HitLocation(int location, boolean rear, String locationName) {
    }

    record BadgeLocation(int location, boolean rear, boolean internal) {
    }

    record BadgeDamage(int amount, boolean critical) {
    }

    static Rectangle placeBadge(Point anchor, int width, int height, Rectangle value) {
        int x = anchor.x - width / 2;
        int y = anchor.y - height / 2;
        if (value != null) {
            y = Math.min(y, value.y - 2 - height);
        }
        return new Rectangle(x, y, width, height);
    }

    private static final class HitDiagramPanel extends JPanel {
        private final ArmorPanel armorPanel;
        private final JPanel diagramCards = new JPanel(new java.awt.CardLayout());
        private final JLabel unavailableLabel = new JLabel(
              Messages.getString("DiceRevealDialog.snapshotUnavailable"), SwingConstants.CENTER);
        private Entity target;
        private Entity snapshotEntity;
        private DiceRevealStep step;
        private java.util.List<DiceRevealStep.DamageLocationChange> pendingHitLocations = java.util.List.of();
        private java.util.List<DiceRevealStep.DamageLocationChange> hitLocations = java.util.List.of();

        private HitDiagramPanel(Game game) {
            super(new BorderLayout());
            armorPanel = new ArmorPanel(game, null) {
                @Override
                public void paintComponent(Graphics graphics) {
                    super.paintComponent(graphics);
                    paintHitMarkers(graphics);
                }
            };
            armorPanel.setFitToWindow(true);
            JPanel diagramCard = new JPanel(new BorderLayout()) {
                @Override
                protected void paintChildren(Graphics graphics) {
                    super.paintChildren(graphics);
                    paintCallouts(graphics);
                }
            };
            diagramCard.setBackground(new Color(0x171B21));
            diagramCard.add(armorPanel, BorderLayout.CENTER);
            setMinimumSize(new Dimension(250, 300));
            setPreferredSize(new Dimension(270, 360));
            diagramCards.add(diagramCard, "diagram");
            diagramCards.add(unavailableLabel, "unavailable");
            add(diagramCards, BorderLayout.CENTER);
        }

        private void displayTarget(Entity target,
                                   DiceRevealStep step,
                                   java.util.List<DiceRevealStep.DamageLocationChange> locations) {
            displayTarget(target, step, locations, false);
        }

        private void displayTarget(Entity target,
                                   DiceRevealStep step,
                                   java.util.List<DiceRevealStep.DamageLocationChange> locations,
                                   boolean append) {
            boolean sameTarget = append && this.target != null && target != null
                  && this.target.getId() == target.getId();
            this.target = target;
            this.step = step;
            setBorder(BorderFactory.createTitledBorder(Messages.getString("DiceRevealDialog.targetDamage")
                  + (target == null ? "" : " — " + target.getShortName())));
            pendingHitLocations = java.util.List.copyOf(locations);
            if (!sameTarget) {
                hitLocations = java.util.List.of();
            }
            snapshotEntity = copyEntity(target);
            if (snapshotEntity == null) {
                ((java.awt.CardLayout) diagramCards.getLayout()).show(diagramCards, "unavailable");
                return;
            }
            showSnapshot(step.beforeAttack());
            repaint();
        }

        private void revealLocations() {
            java.util.List<DiceRevealStep.DamageLocationChange> combined = new java.util.ArrayList<>(hitLocations);
            combined.addAll(pendingHitLocations);
            hitLocations = java.util.List.copyOf(combined);
            pendingHitLocations = java.util.List.of();
            if (step != null) {
                showSnapshot(step.afterAttack());
            }

            armorPanel.repaint();
            diagramCards.repaint();
        }

        private void clearLocations() {
            hitLocations = java.util.List.of();
            pendingHitLocations = java.util.List.of();
            armorPanel.repaint();
            diagramCards.repaint();
        }

        private void showSnapshot(java.util.List<DiceRevealStep.LocationState> locations) {
            if (snapshotEntity == null) {
                return;
            }
            for (DiceRevealStep.LocationState location : locations) {
                snapshotEntity.setArmor(location.armor(), location.location());
                if (snapshotEntity.hasRearArmor(location.location())) {
                    snapshotEntity.setArmor(location.rearArmor(), location.location(), true);
                }
                snapshotEntity.setInternal(location.internal(), location.location());
            }
            armorPanel.displayMek(snapshotEntity);
            ((java.awt.CardLayout) diagramCards.getLayout()).show(diagramCards, "diagram");
        }

        private static Entity copyEntity(Entity entity) {
            if (entity == null) {
                return null;
            }
            try {
                ByteArrayOutputStream bytes = new ByteArrayOutputStream();
                try (ObjectOutputStream output = new ObjectOutputStream(bytes)) {
                    output.writeObject(entity);
                }
                try (ObjectInputStream input = new ObjectInputStream(
                      new ByteArrayInputStream(bytes.toByteArray()))) {
                    return (Entity) input.readObject();
                }
            } catch (IOException | ClassNotFoundException exception) {
                logger.error(exception, "Unable to create a detached damage snapshot for Dice Reveal");
                return null;
            }
        }

        private void paintHitMarkers(Graphics graphics) {
            if (hitLocations.isEmpty()) {
                return;
            }
            Graphics2D g = (Graphics2D) graphics.create();
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            double scale = armorPanel.getDisplayScale();
            AffineTransform scaleTransform = AffineTransform.getScaleInstance(scale, scale);
            Set<HitLocation> renderedLocations = new HashSet<>();
            for (DiceRevealStep.DamageLocationChange change : hitLocations) {
                HitLocation hitLocation = new HitLocation(change.location(), change.rear(), change.locationName());
                if (renderedLocations.add(hitLocation)) {
                    Shape locationShape = armorPanel.getArmorLocationShape(change.location(), change.rear());
                    if (locationShape != null) {
                        Shape scaledShape = scaleTransform.createTransformedShape(locationShape);
                        paintExteriorOutline(g, scaledShape);
                    }
                }
            }
            g.dispose();
        }

        private void paintCallouts(Graphics graphics) {
            if (hitLocations.isEmpty() || snapshotEntity == null) {
                return;
            }
            Map<BadgeLocation, BadgeDamage> damageByLocation = aggregateBadgeDamage(hitLocations);
            Graphics2D g = (Graphics2D) graphics.create();
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            g.setFont(g.getFont().deriveFont(Font.BOLD, 12f));
            FontMetrics metrics = g.getFontMetrics();
            int height = Math.max(18, metrics.getHeight() + 4);
            double scale = armorPanel.getDisplayScale();
            int fallbackDamage = 0;
            boolean fallbackInternal = false;
            boolean fallbackCritical = false;
            Map<Point, BadgePaint> anchoredDamage = new LinkedHashMap<>();
            for (Map.Entry<BadgeLocation, BadgeDamage> entry : damageByLocation.entrySet()) {
                BadgeLocation location = entry.getKey();
                BadgeDamage damage = entry.getValue();
                Point anchor = armorPanel.getLocationLabelAnchor(location.location(), location.rear(),
                      location.internal());
                if (anchor == null) {
                    fallbackDamage += damage.amount();
                    fallbackInternal |= location.internal();
                    fallbackCritical |= damage.critical();
                    continue;
                }
                BadgePaint previous = anchoredDamage.getOrDefault(anchor, new BadgePaint(0, false, false, location));
                anchoredDamage.put(anchor, new BadgePaint(previous.amount() + damage.amount(),
                      previous.critical() || damage.critical(), previous.internal() || location.internal(),
                      previous.location()));
            }
            for (Map.Entry<Point, BadgePaint> entry : anchoredDamage.entrySet()) {
                Point anchor = entry.getKey();
                BadgePaint damage = entry.getValue();
                String label = badgeLabel(new BadgeDamage(damage.amount(), damage.critical()));
                BadgeLocation location = damage.location();
                Rectangle value = armorPanel.getLocationValueBounds(location.location(), location.rear(),
                      location.internal());
                AffineTransform transform = new AffineTransform();
                transform.translate(armorPanel.getX(), armorPanel.getY());
                transform.scale(scale, scale);
                Rectangle valueBounds = value == null ? null : transform.createTransformedShape(value).getBounds();
                Point center = new Point(armorPanel.getX() + (int) Math.round(anchor.x * scale),
                      armorPanel.getY() + (int) Math.round(anchor.y * scale));
                Rectangle badge = placeBadge(center, Math.max(26, metrics.stringWidth(label) + 8), height, valueBounds);
                paintBadge(g, badge.x, badge.y, badge.width, height, label, damage.internal());
            }
            if (fallbackDamage > 0 || fallbackCritical) {
                BadgeDamage fallback = new BadgeDamage(fallbackDamage, fallbackCritical);
                String label = badgeLabel(fallback);
                int width = Math.max(26, metrics.stringWidth(label) + 8);
                paintBadge(g, armorPanel.getX() + (armorPanel.getWidth() - width) / 2, 0,
                      width, height, label, fallbackInternal);
            }
            g.dispose();
        }

        private static void paintBadge(Graphics2D g, int x, int y, int width, int height,
              String label, boolean internal) {
            g.setColor(new Color(0x16, 0x16, 0x16, 235));
            g.fillRoundRect(x, y, width, height, 8, 8);
            g.setColor(internal ? new Color(0xE03E3E) : new Color(0xFFB81C));
            g.setStroke(new BasicStroke(1.5f));
            g.drawRoundRect(x + 1, y + 1, Math.max(0, width - 2), height - 2, 8, 8);
            g.setColor(internal ? new Color(0xFF6B6B) : new Color(0xFFD166));
            int textWidth = g.getFontMetrics().stringWidth(label);
            g.drawString(label, x + (width - textWidth) / 2, y + (height - g.getFontMetrics().getHeight()) / 2
                  + g.getFontMetrics().getAscent());
        }

        private static void paintExteriorOutline(Graphics2D graphics, Shape shape) {
            Area darkHalo = exteriorStroke(shape, 7f);
            graphics.setColor(new Color(0x18212B));
            graphics.fill(darkHalo);
            Area brightEdge = exteriorStroke(shape, 3f);
            graphics.setColor(new Color(0xFF6258));
            graphics.fill(brightEdge);
        }

        private static Area exteriorStroke(Shape shape, float width) {
            Area strokeArea = new Area(new BasicStroke(width, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND)
                  .createStrokedShape(shape));
            strokeArea.subtract(new Area(shape));
            return strokeArea;
        }

        private record BadgePaint(int amount, boolean critical, boolean internal, BadgeLocation location) {
        }

        @Override
        public void addNotify() {
            super.addNotify();
            if (snapshotEntity != null && step != null) {
                showSnapshot(step.beforeAttack());
            } else if (target != null) {
                ((java.awt.CardLayout) diagramCards.getLayout()).show(diagramCards, "unavailable");
            }
        }
    }
}
