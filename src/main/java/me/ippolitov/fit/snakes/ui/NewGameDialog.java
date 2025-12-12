package me.ippolitov.fit.snakes.ui;

import me.ippolitov.fit.snakes.game.GameManager;
import me.ippolitov.fit.snakes.SnakesProto.*;
import javax.swing.*;
import java.awt.*;
import java.awt.event.ActionEvent;

public class NewGameDialog extends JDialog {
    private final GameManager gameManager;
    private JTextField gameNameField;
    private JSpinner widthSpinner;
    private JSpinner heightSpinner;
    private JSpinner foodStaticSpinner;
    private JSpinner delaySpinner;
    private JButton createButton;
    private JButton cancelButton;

    public NewGameDialog(MainWindow parent, GameManager gameManager) {
        super(parent, "Создать новую игру", true);
        this.gameManager = gameManager;
        initializeUI();
    }

    private void initializeUI() {
        setLayout(new BorderLayout());
        setSize(400, 350);
        setLocationRelativeTo(getParent());
        setResizable(false);
        add(createFormPanel(), BorderLayout.CENTER);
        add(createButtonPanel(), BorderLayout.SOUTH);
    }

    private JPanel createFormPanel() {
        JPanel panel = new JPanel(new GridBagLayout());
        panel.setBorder(BorderFactory.createEmptyBorder(20, 20, 20, 20));
        GridBagConstraints gbc = new GridBagConstraints();
        gbc.fill = GridBagConstraints.HORIZONTAL;
        gbc.insets = new Insets(5, 5, 5, 5);
        gbc.gridwidth = 1;

        gbc.gridx = 0; gbc.gridy = 0;
        panel.add(new JLabel("Название игры:"), gbc);
        gbc.gridx = 1;
        gameNameField = new JTextField("Моя игра " + System.currentTimeMillis() % 1000, 15);
        panel.add(gameNameField, gbc);

        gbc.gridx = 0; gbc.gridy = 1;
        panel.add(new JLabel("Ширина поля (10-100):"), gbc);
        gbc.gridx = 1;
        widthSpinner = new JSpinner(new SpinnerNumberModel(40, 10, 100, 5));
        panel.add(widthSpinner, gbc);

        gbc.gridx = 0; gbc.gridy = 2;
        panel.add(new JLabel("Высота поля (10-100):"), gbc);
        gbc.gridx = 1;
        heightSpinner = new JSpinner(new SpinnerNumberModel(30, 10, 100, 5));
        panel.add(heightSpinner, gbc);

        gbc.gridx = 0; gbc.gridy = 3;
        panel.add(new JLabel("Базовая еда (0-100):"), gbc);
        gbc.gridx = 1;
        foodStaticSpinner = new JSpinner(new SpinnerNumberModel(1, 0, 100, 1));
        panel.add(foodStaticSpinner, gbc);

        gbc.gridx = 0; gbc.gridy = 4;
        panel.add(new JLabel("Задержка хода (100-3000 мс):"), gbc);
        gbc.gridx = 1;
        delaySpinner = new JSpinner(new SpinnerNumberModel(1000, 100, 3000, 100));
        panel.add(delaySpinner, gbc);

        gbc.gridx = 0; gbc.gridy = 5;
        gbc.gridwidth = 2;
        JLabel infoLabel = new JLabel("<html><small>Формула еды: Базовая + (количество живых змеек)</small></html>");
        infoLabel.setForeground(Color.GRAY);
        panel.add(infoLabel, gbc);

        return panel;
    }

    private JPanel createButtonPanel() {
        JPanel panel = new JPanel(new FlowLayout(FlowLayout.RIGHT));
        panel.setBorder(BorderFactory.createEmptyBorder(10, 10, 10, 10));
        createButton = new JButton("Создать");
        cancelButton = new JButton("Отмена");
        createButton.addActionListener(this::handleCreate);
        cancelButton.addActionListener(e -> {
            dispose();
            SwingUtilities.invokeLater(() -> {
                Container parent = getParent();
                while (parent != null && !(parent instanceof MainWindow)) parent = parent.getParent();
                if (parent instanceof MainWindow) parent.getComponent(0).requestFocusInWindow();
            });
        });
        panel.add(createButton);
        panel.add(cancelButton);
        return panel;
    }

    private void handleCreate(ActionEvent e) {
        try {
            String gameName = gameNameField.getText().trim();
            if (gameName.isEmpty()) {
                JOptionPane.showMessageDialog(this, "Введите название игры", "Ошибка", JOptionPane.ERROR_MESSAGE);
                return;
            }

            int width = (Integer) widthSpinner.getValue();
            int height = (Integer) heightSpinner.getValue();
            int foodStatic = (Integer) foodStaticSpinner.getValue();
            int stateDelayMs = (Integer) delaySpinner.getValue();

            GameConfig config = GameConfig.newBuilder()
                    .setWidth(width)
                    .setHeight(height)
                    .setFoodStatic(foodStatic)
                    .setStateDelayMs(stateDelayMs)
                    .build();

            gameManager.setGameConfig(config);
            gameManager.setGameName(gameName);
            gameManager.startAsMaster();

            JOptionPane.showMessageDialog(this, "Игра '" + gameName + "' создана!\nВы стали ведущим.",
                    "Игра создана", JOptionPane.INFORMATION_MESSAGE);

            dispose();
            SwingUtilities.invokeLater(() -> {
                Container parent = getParent();
                while (parent != null && !(parent instanceof MainWindow)) parent = parent.getParent();
                if (parent instanceof MainWindow) parent.getComponent(0).requestFocusInWindow();
            });
        } catch (Exception ex) {
            ex.printStackTrace();
            JOptionPane.showMessageDialog(this, "Ошибка при создании игры: " + ex.getMessage(),
                    "Ошибка", JOptionPane.ERROR_MESSAGE);
        }
    }
}