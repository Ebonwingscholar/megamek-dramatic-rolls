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
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.GridLayout;
import java.awt.KeyEventDispatcher;
import java.awt.KeyboardFocusManager;
import java.awt.RenderingHints;
import java.awt.Window;
import java.awt.event.ActionEvent;
import java.awt.event.KeyEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.util.HashMap;
import java.util.Map;
import javax.imageio.ImageIO;
import javax.sound.sampled.AudioInputStream;
import javax.sound.sampled.AudioSystem;
import javax.sound.sampled.Clip;
import javax.sound.sampled.FloatControl;
import javax.swing.AbstractAction;
import javax.swing.Action;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.KeyStroke;
import javax.swing.RootPaneContainer;
import javax.swing.SwingConstants;
import javax.swing.SwingUtilities;
import javax.swing.Timer;

import megamek.client.ui.Messages;
import megamek.client.ui.dialogs.unitDisplay.ArmorPanel;
import megamek.common.game.Game;
import megamek.common.units.Entity;
import megamek.common.units.Mek;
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

    private final Game game;
    private final Runnable advance;
    private final Runnable skipAll;
    private final DieView firstDie = new DieView();
    private final DieView secondDie = new DieView();
    private final JLabel attackerLabel = new JLabel();
    private final JLabel actionLabel = new JLabel();
    private final JLabel targetLabel = new JLabel();
    private final JLabel outcomeLabel = new JLabel(" ");
    private final JLabel instructionLabel = new JLabel(
          Messages.getString("DiceRevealDialog.revealRoll"), SwingConstants.CENTER);
    private final HitDiagramPanel hitDiagram;
    private final Timer animationTimer;
    private final JButton nextButton = new JButton(Messages.getString("DiceRevealDialog.nextButton"));
    private long animationStart;
    private int finalDie1;
    private int finalDie2;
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

    public DiceRevealDialog(Window owner, Game game, Runnable advance, Runnable skipAll) {
        super(owner, Messages.getString("DiceRevealDialog.title"), ModalityType.MODELESS);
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
        setMinimumSize(new Dimension(760, 480));
        setPreferredSize(new Dimension(760, 480));
        pack();
        setLocationRelativeTo(owner);
    }

    public void showStep(DiceRevealStep step) {
        stopAnimation();
        attackerLabel.setText(Messages.getString("DiceRevealDialog.attacker", step.attackerName()));
        actionLabel.setText(Messages.getString("DiceRevealDialog.action", step.actionName()));
        targetLabel.setText(Messages.getString("DiceRevealDialog.targetNumber", step.targetNumber()));
        outcomeLabel.setText(" ");
        instructionLabel.setText(Messages.getString("DiceRevealDialog.revealRoll"));
        finalDie1 = step.die1();
        finalDie2 = step.die2();
        landed = false;
        firstDie.setFace(randomFace(0));
        secondDie.setFace(randomFace(firstDie.face()));

        Entity target = game.getEntity(step.targetUnitId());
        hitDiagram.displayTarget(step, target, step.hit() ? step.hitLocations() : java.util.List.of());
        playRollSound();
        animationStart = System.nanoTime();
        animationTimer.start();
        SwingUtilities.invokeLater(nextButton::requestFocusInWindow);
    }

    private JPanel createContent() {
        JPanel content = new JPanel(new BorderLayout(12, 12));
        content.setBorder(BorderFactory.createEmptyBorder(12, 12, 12, 12));
        JPanel rollPanel = new JPanel(new BorderLayout(6, 8));
        JPanel info = new JPanel(new GridLayout(0, 1, 2, 2));
        info.add(attackerLabel);
        info.add(actionLabel);
        info.add(targetLabel);
        rollPanel.add(info, BorderLayout.NORTH);

        JPanel dice = new JPanel();
        dice.add(firstDie);
        dice.add(secondDie);
        rollPanel.add(dice, BorderLayout.CENTER);

        JPanel result = new JPanel(new GridLayout(0, 1, 4, 4));
        outcomeLabel.setFont(outcomeLabel.getFont().deriveFont(Font.BOLD, 18f));
        outcomeLabel.setHorizontalAlignment(SwingConstants.CENTER);
        result.add(outcomeLabel);
        result.add(instructionLabel);
        rollPanel.add(result, BorderLayout.SOUTH);

        hitDiagram.setBorder(BorderFactory.createTitledBorder(Messages.getString("DiceRevealDialog.targetDamage")));
        content.setPreferredSize(new Dimension(760, 480));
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
            advance.run();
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
        DiceRevealStep step = hitDiagram.currentStep();
        landed = true;
        instructionLabel.setText(Messages.getString("DiceRevealDialog.nextRoll"));
        if (step != null) {
            String outcome = Messages.getString(step.hit() ? "DiceRevealDialog.hit" : "DiceRevealDialog.miss");
            outcomeLabel.setText(outcome);
            outcomeLabel.setForeground(step.hit() ? new Color(0x247A38) : new Color(0xA52A2A));
            hitDiagram.revealLocations();
        }
    }

    private void stopAnimation() {
        animationTimer.stop();
        if (clip != null) {
            clip.stop();
            clip.close();
            clip = null;
        }
    }

    private void playRollSound() {
        try (var stream = DiceRevealDialog.class.getResourceAsStream(SOUND_PATH)) {
            if (stream == null) {
                logger.error("Dice Reveal sound resource is missing: {}", SOUND_PATH);
                return;
            }
            int masterVolume = GUIPreferences.getInstance().getMasterVolume();
            if (masterVolume <= 0) {
                return;
            }
            clip = AudioSystem.getClip();
            try (AudioInputStream audioStream = AudioSystem.getAudioInputStream(stream)) {
                clip.open(audioStream);
            }
            if (clip.isControlSupported(FloatControl.Type.MASTER_GAIN)) {
                FloatControl gain = (FloatControl) clip.getControl(FloatControl.Type.MASTER_GAIN);
                float volume = Math.min(1.0f, masterVolume / 100.0f);
                float decibels = (float) (20.0 * Math.log10(volume));
                gain.setValue(Math.max(gain.getMinimum(), Math.min(gain.getMaximum(), decibels)));
            }
            clip.start();
        } catch (Exception exception) {
            logger.error(exception, "Unable to play the Dice Reveal roll sound");
        }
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

    private static final class DieView extends JPanel {
        private int face = 1;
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

        private int face() {
            return face;
        }

        private void setFace(int face) {
            this.face = face;
            repaint();
        }

        @Override
        public void paintComponent(Graphics graphics) {
            super.paintComponent(graphics);
            BufferedImage image = images.get(face);
            if (image != null) {
                graphics.drawImage(image, 0, 0, getWidth(), getHeight(), null);
                return;
            }
            Graphics2D g = (Graphics2D) graphics.create();
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            int size = Math.min(getWidth(), getHeight()) - 8;
            int x = (getWidth() - size) / 2;
            int y = (getHeight() - size) / 2;
            g.setColor(new Color(0xF5F5F3));
            g.fillRoundRect(x, y, size, size, 16, 16);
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

    private static final class HitDiagramPanel extends JPanel {
        private static final Map<Integer, int[]> MEK_MARKERS = Map.of(
              Mek.LOC_HEAD, new int[] { 62, 16 },
              Mek.LOC_CENTER_TORSO, new int[] { 62, 61 },
              Mek.LOC_LEFT_TORSO, new int[] { 40, 54 },
              Mek.LOC_RIGHT_TORSO, new int[] { 84, 54 },
              Mek.LOC_LEFT_ARM, new int[] { 14, 63 },
              Mek.LOC_RIGHT_ARM, new int[] { 111, 63 },
              Mek.LOC_LEFT_LEG, new int[] { 37, 108 },
              Mek.LOC_RIGHT_LEG, new int[] { 87, 108 });

        private final ArmorPanel armorPanel;
        private final JLabel damageBadge = new JLabel(" ", SwingConstants.CENTER);
        private Entity target;
        private java.util.List<String> pendingHitLocations = java.util.List.of();
        private java.util.List<String> hitLocations = java.util.List.of();
        private DiceRevealStep step;

        private HitDiagramPanel(Game game) {
            super(new BorderLayout());
            damageBadge.setOpaque(true);
            damageBadge.setBorder(BorderFactory.createEmptyBorder(5, 6, 5, 6));
            armorPanel = new ArmorPanel(game, null) {
                @Override
                public void paintComponent(Graphics graphics) {
                    super.paintComponent(graphics);
                    paintHitMarkers(graphics);
                }
            };
            armorPanel.setFitToWindow(true);
            setMinimumSize(new Dimension(250, 300));
            setPreferredSize(new Dimension(270, 360));
            add(damageBadge, BorderLayout.NORTH);
            add(armorPanel, BorderLayout.CENTER);
        }

        private void displayTarget(DiceRevealStep step, Entity target, java.util.List<String> locations) {
            this.step = step;
            this.target = target;
            pendingHitLocations = java.util.List.copyOf(locations);
            hitLocations = java.util.List.of();
            damageBadge.setText(formatDamageBadge(step));
            if (target != null && armorPanel.isDisplayable()) {
                armorPanel.displayMek(target);
            }
            repaint();
        }

        private void revealLocations() {
            hitLocations = pendingHitLocations;
            armorPanel.repaint();
        }

        private DiceRevealStep currentStep() {
            return step;
        }

        private String formatDamageBadge(DiceRevealStep currentStep) {
            if (!currentStep.hit()) {
                return " ";
            }
            if (currentStep.damageChanges().isEmpty()) {
                String summary = currentStep.damageSummary().isBlank()
                      ? Messages.getString("DiceRevealDialog.noLocationDetails") : currentStep.damageSummary();
                return "<html><b>" + Messages.getString("DiceRevealDialog.locationsHit")
                      + "</b><br>" + summary + "</html>";
            }
            StringBuilder badge = new StringBuilder("<html><b>")
                  .append(Messages.getString("DiceRevealDialog.locationsDamage")).append("</b><br>");
            for (DiceRevealStep.DamageLocationChange change : currentStep.damageChanges()) {
                badge.append(change.locationName());
                if (change.rear()) {
                    badge.append(" (rear)");
                }
                badge.append(": -").append(change.armorDamage()).append(" armor, -")
                      .append(change.internalDamage()).append(" internal; ")
                      .append(Messages.getString("DiceRevealDialog.armor")).append(" ")
                      .append(Messages.getString("DiceRevealDialog.before")).append(" ")
                      .append(change.armorBefore()).append(" -> ")
                      .append(Messages.getString("DiceRevealDialog.after")).append(" ").append(change.armorAfter())
                      .append(", ")
                      .append(Messages.getString("DiceRevealDialog.internal")).append(" ")
                      .append(Messages.getString("DiceRevealDialog.before")).append(" ")
                      .append(change.internalBefore()).append(" -> ")
                      .append(Messages.getString("DiceRevealDialog.after")).append(" ")
                      .append(change.internalAfter());
                if (change.critical()) {
                    badge.append(" (critical)");
                }
                badge.append("<br>");
            }
            return badge.append("</html>").toString();
        }

        private void paintHitMarkers(Graphics graphics) {
            if (!(target instanceof Mek) || hitLocations.isEmpty()) {
                return;
            }
            java.awt.Rectangle bounds = armorPanel.getContentBounds();
            if (bounds == null || bounds.width <= 0 || bounds.height <= 0) {
                return;
            }
            Graphics2D g = (Graphics2D) graphics.create();
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            double scale = armorPanel.getDisplayScale();
            for (int location = 0; location < target.locations(); location++) {
                String name = target.getLocationName(location);
                if (name == null || !hitLocations.contains(name)) {
                    continue;
                }
                int[] marker = MEK_MARKERS.get(location);
                if (marker == null) {
                    continue;
                }
                int x = (int) ((bounds.x + marker[0] * bounds.width / 190.0) * scale);
                int y = (int) ((bounds.y + marker[1] * bounds.height / 230.0) * scale);
                g.setColor(Color.WHITE);
                g.fillOval(x - 9, y - 9, 18, 18);
                g.setColor(new Color(0xD71920));
                g.fillOval(x - 7, y - 7, 14, 14);
                g.setColor(new Color(0x7F1015));
                g.drawOval(x - 7, y - 7, 14, 14);
            }
            g.dispose();
        }

        @Override
        public void addNotify() {
            super.addNotify();
            if (target != null) {
                armorPanel.displayMek(target);
            }
        }
    }
}
