package ui;

import game.*;
import learning.Learner;
import training.*;
import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.filechooser.FileNameExtensionFilter;
import javax.swing.table.DefaultTableModel;
import java.awt.*;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.nio.file.*;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

/** All Swing mutations stay on the event-dispatch thread; training uses a SwingWorker. */
public final class Workbench extends JPanel {
    static { Theme.install(); }
    private final JTextField folder = new JTextField("runs/experiment-" +
            LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss")), 28);
    private final JSpinner games = new JSpinner(new SpinnerNumberModel(1000, 1, 1_000_000, 100));
    private final JComboBox<Learner.Kind> learnerKind = new JComboBox<>(Learner.Kind.values());
    private final InsightsPanel insights = new InsightsPanel();
    private final RankingsPanel rankings = new RankingsPanel();
    private final JTabbedPane knowledgeViews = new JTabbedPane();
    private final ReviewPanel reviews = new ReviewPanel();
    private final DiagnosticsPanel diagnostics = new DiagnosticsPanel();
    private final JCheckBox reviewEnabled = new JCheckBox("Save completed-game review details", true);
    private final JButton continueReviews = new JButton("Fork and record reviews...");
    private final JButton upgrade = new JButton("Legacy upgrade to v8...");
    private final JButton upgradeEvents = new JButton("Experimental v11 event replay...");
    private final ExplanationPanel explanation = new ExplanationPanel();
    private final JTabbedPane resultViews = new JTabbedPane();
    // Force the Number overload so 64-bit seeds are not rounded through a double.
    private final JSpinner seed = new JSpinner(new SpinnerNumberModel((Number) RandomSource.freshSeed(), Long.MIN_VALUE, Long.MAX_VALUE, 1L));
    private final JCheckBox randomSeed = new JCheckBox("Random each run", true);
    private final JButton start = new JButton("Start new run"), resume = new JButton("Resume latest..."),
            open = new JButton("Open results..."), stop = new JButton("Stop & save");
    private final JProgressBar progress = new JProgressBar();
    private final JLabel status = Theme.label("Ready. Choose a game count and start an experiment.", 12, Theme.MUTED);
    private final JLabel totalValue = metricValue("0"), averageValue = metricValue("--"),
            evaluationValue = metricValue("--"), baselineValue = metricValue("--");
    private final JLabel details = Theme.label("Training uses official score increases only. Games continue beyond 2048.", 12, Theme.MUTED);
    private final LearningChart chart = new LearningChart();
    private final DistributionChart distribution = new DistributionChart();
    private final DefaultTableModel tableModel = new DefaultTableModel(
            new String[]{"Game", "Session", "Score", "Highest tile", "Moves", "Exploration", "Group", "Changed choices"}, 0) {
        @Override public boolean isCellEditable(int row, int col) { return false; }
        @Override public Class<?> getColumnClass(int column) { return column == 2 || column == 3 ? Long.class : column == 5 || column == 6 ? String.class : Integer.class; }
    };
    private final JTabbedPane tabs = new JTabbedPane();
    private final JComboBox<Path> checkpoints = new JComboBox<>();
    private final JButton loadModel = new JButton("Watch selected"), browseModel = new JButton("Browse model...");
    private final JLabel modelLabel = Theme.label("Random baseline - load a model to watch learned play", 16, Theme.INK);
    private final JLabel playScore = metricValue("0"), playTile = metricValue("2");
    private final JLabel playStatus = Theme.label("Paused", 13, Theme.MUTED);
    private final MoveOverviewPanel overview = new MoveOverviewPanel();
    private static final int[] DELAYS = {2000, 1000, 500, 250, 120, 60, 25, 8, 1};
    private int speedLevel = 3;
    private final JLabel speedLabel = new JLabel();
    private final JButton slower = new JButton("Slower"), faster = new JButton("Faster"), toEnd = new JButton("Play to end");
    private final JSpinner playSeed = new JSpinner(new SpinnerNumberModel((Number) 2026L, Long.MIN_VALUE, Long.MAX_VALUE, 1L));
    private final JButton play = new JButton("Play"), pause = new JButton("Pause"), step = new JButton("Step forward"), reset = new JButton("New game");
    private final Timer timer = new Timer(DELAYS[3], e -> takeStep());
    private RandomSource spawnRandom = new RandomSource(2026), actionRandom = new RandomSource(2026 ^ 91);
    private Board board = Board.start(spawnRandom);
    private final BoardView boardView = new BoardView(board);
    private Learner watched;
    private Board decisionBoard;
    private Learner decisionLearner;
    private int nextAction = -1;
    private final JButton back = new JButton("Step back");
    /** Positions before each watched move, so Step back can restore the board, both random generators and the tally exactly. */
    private record Position(Board board, long spawnState, long actionState, int action, Learner learner, MoveOverviewPanel.Tally tally) {}
    private final java.util.ArrayDeque<Position> past = new java.util.ArrayDeque<>();
    private static final int HISTORY_LIMIT = 50_000;
    private boolean busy, closeAfterSave;
    private AtomicBoolean stopRequested = new AtomicBoolean();
    private JFrame window;

    public Workbench() {
        Theme.install();
        setBackground(Theme.BACKGROUND); setLayout(new BorderLayout(0, 18)); setBorder(new EmptyBorder(22, 26, 18, 26));
        JPanel heading = new JPanel(new BorderLayout(15, 0));
        JLabel badge = Theme.label(" 2048 ", 27, Color.WHITE);
        badge.setOpaque(true); badge.setBackground(Theme.TEAL); badge.setBorder(new EmptyBorder(8, 8, 8, 8));
        heading.add(badge, BorderLayout.WEST);
        JPanel titles = new JPanel(new GridLayout(2, 1, 0, 2));
        JLabel title = Theme.label("Learning lab", 27, Theme.INK); title.setFont(title.getFont().deriveFont(Font.BOLD));
        titles.add(title); titles.add(Theme.label("Learn from score. Keep the experience. Watch the progress.", 13, Theme.MUTED));
        heading.add(titles); JPanel openArea = new JPanel(new GridBagLayout()); openArea.add(open);
        heading.add(openArea, BorderLayout.EAST); add(heading, BorderLayout.NORTH);
        tabs.addTab("  Learning & results  ", trainingPanel());
        tabs.addTab("  Simulation  ", watchPanel()); add(tabs);
        JPanel footer = new JPanel(new BorderLayout(12, 0)); footer.add(status); progress.setPreferredSize(new Dimension(220, 15));
        footer.add(progress, BorderLayout.EAST); add(footer, BorderLayout.SOUTH);
        stop.setEnabled(false);
        randomSeed.addActionListener(e -> seed.setEnabled(!busy && !randomSeed.isSelected()));
        start.addActionListener(e -> beginNew()); resume.addActionListener(e -> resumeRun());
        continueReviews.addActionListener(e -> resumeWithReviews());
        upgrade.addActionListener(e -> upgradeAndContinue());
        upgradeEvents.addActionListener(e -> upgradeEventsAndContinue());
        open.addActionListener(e -> openResults());
        stop.addActionListener(e -> { stopRequested.set(true); stop.setEnabled(false); status.setText("Finishing the current game, then saving..."); });
        loadModel.addActionListener(e -> { Path selected = (Path) checkpoints.getSelectedItem(); if (selected != null) loadForWatching(selected); });
        browseModel.addActionListener(e -> { Path selected = chooseModel(); if (selected != null) loadForWatching(selected); });
        play.addActionListener(e -> { if (!board.gameOver()) { timer.start(); playStatus.setText("Playing"); } });
        pause.addActionListener(e -> { timer.stop(); updateBoard(); }); step.addActionListener(e -> { timer.stop(); takeStep(); });
        back.addActionListener(e -> { timer.stop(); stepBack(); });
        back.setToolTipText("Undo the last move. Stepping forward again replays the same move and new tile.");
        reset.addActionListener(e -> newGame());
        slower.addActionListener(e -> setSpeed(speedLevel - 1)); faster.addActionListener(e -> setSpeed(speedLevel + 1));
        toEnd.addActionListener(e -> playToEnd()); setSpeed(speedLevel);
        updateBoard();
    }

    private JPanel trainingPanel() {
        JPanel content = new JPanel(new BorderLayout(0, 14)); content.setBorder(new EmptyBorder(14, 0, 0, 0));
        JPanel top = new JPanel(new BorderLayout(0, 12));
        JPanel controls = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
        controls.add(new JLabel("Games")); games.setPreferredSize(new Dimension(88, 29)); controls.add(games);
        controls.add(new JLabel("Run seed")); seed.setEditor(new JSpinner.NumberEditor(seed, "0"));
        seed.setPreferredSize(new Dimension(180, 29)); seed.setEnabled(false);
        seed.setToolTipText("The starting seed for the whole run. Every training game gets a different seed. The chosen run seed is saved.");
        randomSeed.setToolTipText("Choose a fresh seed for each new run. Uncheck to reproduce a particular run. Resuming continues the saved sequence.");
        controls.add(seed); controls.add(randomSeed);
        controls.add(learnerKind);
        controls.add(start); controls.add(resume); controls.add(stop);
        start.setToolTipText("Start an untrained v14 interpretable model: named board facts and exact-value patterns, learning after every move. All learned values start at zero.");
        JPanel paths = new JPanel(new BorderLayout(8, 0)); paths.add(new JLabel("New run folder"), BorderLayout.WEST); paths.add(folder);
        JPanel reviewControls = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 6));
        reviewEnabled.setToolTipText("Save outcome comparisons for the Game reviews tab. Stable learning still uses completed trajectories when this is off.");
        continueReviews.setToolTipText("Continue a saved model while recording completed-game details in a new folder; preserve the original run.");
        upgrade.setToolTipText("Preserve the earlier v6/v7-to-v8 upgrade workflow. For the new version 10, use Start new run.");
        upgradeEvents.setToolTipText("Fork a v8 model with direct event targets and exploration-safe preparation sequences. Calibration improved in testing; playing-strength improvement is not yet proven.");
        reviewControls.add(reviewEnabled); reviewControls.add(continueReviews); reviewControls.add(upgradeEvents); reviewControls.add(upgrade);
        reviewControls.add(Theme.label("New runs: v14 (learns after every move)", 12, Theme.MUTED)); paths.add(reviewControls, BorderLayout.SOUTH);
        top.add(controls, BorderLayout.NORTH); top.add(paths, BorderLayout.CENTER);
        JPanel metrics = new JPanel(new GridLayout(1, 4, 12, 0));
        metrics.add(metric("GAMES TRAINED", totalValue)); metrics.add(metric("LAST 100 AVERAGE", averageValue));
        metrics.add(metric("MODEL EVALUATION", evaluationValue)); metrics.add(metric("RANDOM BASELINE", baselineValue));
        top.add(metrics, BorderLayout.SOUTH); content.add(top, BorderLayout.NORTH);
        JPanel middle = new JPanel(new BorderLayout(0, 12));
        JPanel graph = Theme.card(); graph.add(Theme.label("Is it getting better?", 17, Theme.INK), BorderLayout.NORTH);
        graph.add(chart); graph.add(Theme.label("Orange band: approximate 95% interval for the evaluation mean. Evaluation never trains the model.", 11, Theme.MUTED), BorderLayout.SOUTH);
        middle.add(graph);
        JPanel bottom = new JPanel(new BorderLayout(12, 0));
        JPanel tableCard = Theme.card(); tableCard.add(Theme.label("Recent games", 16, Theme.INK), BorderLayout.NORTH);
        JTable table = new JTable(tableModel); table.setRowHeight(23); table.setAutoCreateRowSorter(true); table.setFillsViewportHeight(true);
        table.setGridColor(Theme.GRID); table.setShowVerticalLines(false);
        JScrollPane scroll = new JScrollPane(table); scroll.setColumnHeaderView(table.getTableHeader());
        scroll.setBorder(BorderFactory.createEmptyBorder()); scroll.setPreferredSize(new Dimension(560, 150));
        tableCard.add(scroll); bottom.add(tableCard);
        JPanel distributionCard = Theme.card(); JComboBox<String> distributionMode = new JComboBox<>(new String[]{"Score distribution", "Highest tiles reached"});
        distributionMode.addActionListener(e -> distribution.setScores(distributionMode.getSelectedIndex() == 0));
        distributionCard.add(distributionMode, BorderLayout.NORTH);
        distributionCard.add(distribution); distributionCard.setPreferredSize(new Dimension(320, 190)); bottom.add(distributionCard, BorderLayout.EAST);
        middle.add(bottom, BorderLayout.SOUTH);
        knowledgeViews.addTab("Overview",rankings.overview(() -> knowledgeViews.setSelectedIndex(1))); knowledgeViews.addTab("Learned factors",rankings); knowledgeViews.addTab("Example boards",insights);
        JTextArea learningGuide = ExplanationPanel.textArea(); learningGuide.setBorder(new EmptyBorder(18,20,18,20));
        learningGuide.setText("NEW V14 MODELS\n\n" + learning.RankingCatalog.ONLINE_GUIDE + "\n\nV13 MODELS\n\n" + learning.RankingCatalog.SIZED_GUIDE + "\n\nV12 MODELS\n\n" + learning.RankingCatalog.RELATIVE_GUIDE + "\n\nEARLIER MODELS\n\n" + learning.RankingCatalog.GUIDE
                + "\n\nHOW TO READ THE VALUES\n\n" + learning.RankingCatalog.UNITS
                + "\n\nHOW MUCH SUPPORT A VALUE HAS\n\n" + learning.RankingCatalog.EXPOSURE
                + "\n\nWHY A CORNER PREFERENCE MAY NOT WIN\n\nV12 uses one relative-position term with equal-tile context; earlier summaries combine two position terms. The same move can also change neighbours, empty cells, "
                + "merge opportunities, tile movement and local patterns. Their combined value determines the chosen move. Summary views reuse entries from the detailed tables."
                + "\n\nWHAT WE STILL NEED TO UNDERSTAND\n\nPlaying strength and score accuracy are separate questions. A model can choose useful moves while overestimating their scores. "
                + "Correcting its estimates has not consistently improved play in our tests. We have not established one cause of slower learning. "
                + "These tables let us identify a specific surprising preference and inspect how it affects saved decisions before choosing another experiment."
                + "\n\nThe overview is captured when you open a model or finish training. Browsing it does not update weights or play any games.");
        knowledgeViews.addTab("How learning works",new JScrollPane(learningGuide));
        resultViews.addTab("Scores and games", middle); resultViews.addTab("What it learned", knowledgeViews);
        resultViews.addTab("Game reviews", reviews);
        resultViews.addTab("Exploration & replay", diagnostics);
        resultViews.addChangeListener(e -> { metrics.setVisible(resultViews.getSelectedIndex() != 1 && resultViews.getSelectedIndex() != 2); top.revalidate(); });
        content.add(resultViews); content.add(details, BorderLayout.SOUTH);
        return content;
    }

    private JPanel watchPanel() {
        JPanel content = new JPanel(new BorderLayout(12, 12)); content.setBorder(new EmptyBorder(14, 0, 0, 0));
        JPanel controls = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
        checkpoints.setPreferredSize(new Dimension(330, 29));
        checkpoints.setRenderer(new DefaultListCellRenderer() {
            @Override public Component getListCellRendererComponent(JList<?> list, Object value, int index, boolean selected, boolean focus) {
                return super.getListCellRendererComponent(list, value instanceof Path p ? p.getFileName().toString() : "Choose a checkpoint", index, selected, focus);
            }
        });
        controls.add(checkpoints); controls.add(loadModel); controls.add(browseModel);
        JButton random = new JButton("Random baseline");
        random.addActionListener(e -> { watched = null; past.clear(); modelLabel.setText("Random baseline - uniform legal moves"); newGame(); });
        controls.add(random); content.add(controls, BorderLayout.NORTH);
        JPanel current = new JPanel(new BorderLayout(0, 8)); current.add(modelLabel, BorderLayout.NORTH); current.add(boardView);
        JPanel below = new JPanel(new BorderLayout(0, 8));
        JPanel scores = new JPanel(new GridLayout(1, 2, 12, 0));
        scores.add(metric("SCORE", playScore)); scores.add(metric("HIGHEST TILE", playTile)); below.add(scores, BorderLayout.NORTH);
        below.add(overview); below.add(playStatus, BorderLayout.SOUTH); current.add(below, BorderLayout.SOUTH);
        current.setMinimumSize(new Dimension(340, 400));
        JSplitPane split = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, current, explanation);
        split.setResizeWeight(.4); split.setDividerLocation(440); split.setBorder(BorderFactory.createEmptyBorder());
        content.add(split);
        JPanel playback = Theme.card(); JPanel buttons = new JPanel(new WrapLayout(FlowLayout.LEFT, 7, 2)); buttons.setBackground(Color.WHITE);
        buttons.add(play); buttons.add(pause); buttons.add(back); buttons.add(step); buttons.add(reset);
        slower.setToolTipText("Longer pause between moves"); faster.setToolTipText("Shorter pause between moves");
        toEnd.setToolTipText("Play the rest of this game at once, then show the final position");
        buttons.add(slower); buttons.add(speedLabel); buttons.add(faster); buttons.add(toEnd);
        buttons.add(new JLabel("Game seed")); playSeed.setPreferredSize(new Dimension(105, 28)); buttons.add(playSeed);
        playback.add(buttons); content.add(playback, BorderLayout.SOUTH);
        return content;
    }

    private static JLabel metricValue(String text) { JLabel label = Theme.label(text, 27, Theme.INK); label.setFont(label.getFont().deriveFont(Font.BOLD)); return label; }
    private static JPanel metric(String title, JLabel value) { JPanel card = Theme.card(); card.add(Theme.label(title, 11, Theme.MUTED), BorderLayout.NORTH); card.add(value); return card; }

    private Path chooseModel() {
        JFileChooser chooser = new JFileChooser(); chooser.setDialogTitle("Choose a 2048 checkpoint");
        chooser.setFileFilter(new FileNameExtensionFilter("2048 model checkpoint", "model"));
        try { Path path = Path.of(folder.getText()); if (Files.isDirectory(path)) chooser.setCurrentDirectory(path.toFile()); }
        catch (InvalidPathException ignored) { /* A chooser can repair an invalid typed folder. */ }
        Path latest = newestCheckpoint();
        if (latest != null) { chooser.setCurrentDirectory(latest.getParent().toFile()); chooser.setSelectedFile(latest.toFile()); }
        return chooser.showOpenDialog(this) == JFileChooser.APPROVE_OPTION ? chooser.getSelectedFile().toPath() : null;
    }

    /** The most recently modified latest.model under runs/, so the chooser opens on the newest run. */
    private static Path newestCheckpoint() {
        Path runs = Path.of("runs");
        if (!Files.isDirectory(runs)) return null;
        try (java.util.stream.Stream<Path> dirs = Files.list(runs)) {
            return dirs.map(d -> d.resolve("latest.model")).filter(Files::isRegularFile)
                    .max(java.util.Comparator.comparing(m -> m.toFile().lastModified())).map(Path::toAbsolutePath).orElse(null);
        } catch (java.io.IOException | RuntimeException e) { return null; }
    }

    private void beginNew() {
        int count = ((Number) games.getValue()).intValue();
        Path directory;
        long initialSeed;
        try {
            directory = Path.of(folder.getText()).toAbsolutePath().normalize();
            if (randomSeed.isSelected()) seed.setValue(RandomSource.freshSeed());
            else seed.commitEdit();
            initialSeed = ((Number) seed.getValue()).longValue();
        }
        catch (Exception e) { error(e); return; }
        startTraining(null, directory, count, initialSeed);
    }
    private void resumeRun() {
        Path checkpoint = chooseModel(); if (checkpoint == null) return;
        if (!checkpoint.getFileName().toString().equals("latest.model")) {
            error(new IllegalArgumentException("Resume latest.model to preserve this run's history. Older checkpoints can be watched or forked with the command line.")); return;
        }
        Path directory = Trainer.directoryOf(checkpoint); folder.setText(directory.toString());
        startTraining(checkpoint, directory, ((Number) games.getValue()).intValue(), 0);
    }

    private void startTraining(Path checkpoint, Path directory, int count, long initialSeed) {
        startTraining(checkpoint, directory, count, initialSeed, null);
    }
    private void resumeWithReviews() {
        Path checkpoint = chooseModel(); if (checkpoint == null) return;
        Path original = Trainer.directoryOf(checkpoint);
        Path directory = original.resolveSibling(original.getFileName() + "-reviews-" +
                LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss-SSS")));
        folder.setText(directory.toString());
        startTraining(checkpoint, directory, ((Number) games.getValue()).intValue(), 0, true);
    }
    private void startTraining(Path checkpoint, Path directory, int count, long initialSeed, Boolean reviewOverride) {
        startTraining(checkpoint, directory, count, initialSeed, reviewOverride, UpgradeMode.NONE);
    }
    private enum UpgradeMode { NONE, LEGACY_V8, DIRECT_EVENTS }
    private void upgradeAndContinue() {
        Path checkpoint = chooseModel(); if (checkpoint == null) return;
        Path original = Trainer.directoryOf(checkpoint);
        Path directory = original.resolveSibling(original.getFileName() + "-v8-" +
                LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss-SSS")));
        folder.setText(directory.toString());
        startTraining(checkpoint, directory, ((Number) games.getValue()).intValue(), 0, null, UpgradeMode.LEGACY_V8);
    }
    private void upgradeEventsAndContinue() {
        Path checkpoint = chooseModel(); if (checkpoint == null) return;
        Path original = Trainer.directoryOf(checkpoint);
        Path directory = original.resolveSibling(original.getFileName() + "-v11-events-" +
                LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss-SSS")));
        folder.setText(directory.toString());
        startTraining(checkpoint, directory, ((Number) games.getValue()).intValue(), 0, null, UpgradeMode.DIRECT_EVENTS);
    }
    private void startTraining(Path checkpoint, Path directory, int count, long initialSeed, Boolean reviewOverride, UpgradeMode upgradeMode) {
        if (busy) return;
        setBusy(true); timer.stop(); stopRequested = new AtomicBoolean();
        progress.setMaximum(count); progress.setValue(0); status.setText("Preparing training...");
        Learner.Kind selectedKind = (Learner.Kind) learnerKind.getSelectedItem();
        boolean selectedReview = reviewEnabled.isSelected();
        new SwingWorker<TrainingState, Trainer.Snapshot>() {
            @Override protected TrainingState doInBackground() throws Exception {
                TrainingState state;
                if (checkpoint == null) {
                    Trainer.requireNewDirectory(directory); state = new TrainingState(initialSeed, 100, 32, selectedKind);
                    state.reviewEnabled = selectedReview;
                }
                else state = switch (upgradeMode) {
                    case NONE -> Checkpoint.load(checkpoint);
                    case LEGACY_V8 -> Trainer.upgrade(checkpoint, directory);
                    case DIRECT_EVENTS -> Trainer.upgradeEventReplay(checkpoint, directory);
                };
                if (reviewOverride != null) { Trainer.requireNewDirectory(directory); state.reviewEnabled = reviewOverride; }
                SwingUtilities.invokeLater(() -> seed.setValue(state.seed));
                Trainer.run(state, directory, count, stopRequested, snapshot -> publish(snapshot));
                return state;
            }
            @Override protected void process(List<Trainer.Snapshot> snapshots) {
                var snapshot = snapshots.get(snapshots.size() - 1);
                updateResults(snapshot.games(), snapshot.evaluations());
                insights.setData(snapshot.insights());
                reviews.setData(snapshot.reviews(), snapshot.reviewEnabled());
                reviews.setLearningStatus(snapshot.outcomeStatus());
                diagnostics.setData(snapshot.games(), snapshot.millis(), snapshot.observedMoves(), snapshot.outcomeStatus());
                learnerKind.setSelectedItem(snapshot.kind());
                progress.setValue(snapshot.completed());
                status.setText(snapshot.status() + "  |  " + snapshot.completed() + " / " + snapshot.requested() + " this session");
                details.setText(String.format("Current exploration schedule: %.1f%%   |   Recent mean: %,.0f   |   Elapsed: %.1f min   |   Score is the only reward",
                        snapshot.epsilon() * 100, snapshot.recentAverage(), snapshot.millis() / 60000.0)
                        + "   |   Game review records: " + (snapshot.reviewEnabled() ? "on" : "off"));
            }
            @Override protected void done() {
                setBusy(false);
                try { TrainingState state = get(); showRankings(state); rankings.identify(directory.resolve("latest.model")); refreshCheckpoints(directory); }
                catch (Exception e) { error(e.getCause() == null ? e : e.getCause()); }
                if (closeAfterSave && window != null) window.dispose();
            }
        }.execute();
    }

    private void setBusy(boolean value) {
        rankings.setTraining(value);
        busy = value; start.setEnabled(!value); resume.setEnabled(!value); open.setEnabled(!value); stop.setEnabled(value);
        reviewEnabled.setEnabled(!value); continueReviews.setEnabled(!value); upgrade.setEnabled(!value); upgradeEvents.setEnabled(!value);
        games.setEnabled(!value); randomSeed.setEnabled(!value); seed.setEnabled(!value && !randomSeed.isSelected());
        folder.setEnabled(!value); learnerKind.setEnabled(!value);
    }
    private void openResults() {
        Path path = chooseModel(); if (path == null) return;
        open.setEnabled(false); start.setEnabled(false); resume.setEnabled(false); status.setText("Loading results...");
        continueReviews.setEnabled(false);
        upgrade.setEnabled(false); upgradeEvents.setEnabled(false);
        new SwingWorker<TrainingState, Void>() {
            @Override protected TrainingState doInBackground() throws Exception { return Checkpoint.load(path); }
            @Override protected void done() {
                open.setEnabled(true); start.setEnabled(!busy); resume.setEnabled(!busy);
                continueReviews.setEnabled(!busy);
                upgrade.setEnabled(!busy); upgradeEvents.setEnabled(!busy);
                try { TrainingState state = get(); preview(state); rankings.identify(path); folder.setText(Trainer.directoryOf(path).toString());
                    refreshCheckpoints(Trainer.directoryOf(path)); status.setText("Loaded " + path.getFileName() + " - " + state.games.size() + " games"); }
                catch (Exception e) { error(e.getCause() == null ? e : e.getCause()); }
            }
        }.execute();
    }
    private void refreshCheckpoints(Path directory) throws Exception {
        checkpoints.removeAllItems();
        for (String name : new String[]{"latest.model", "best.model"}) if (Files.exists(directory.resolve(name))) checkpoints.addItem(directory.resolve(name));
        Path archive = directory.resolve("checkpoints");
        if (Files.isDirectory(archive)) try (var paths = Files.list(archive)) {
            paths.filter(p -> p.toString().endsWith(".model")).sorted(java.util.Comparator.reverseOrder()).forEach(checkpoints::addItem);
        }
    }

    private void loadForWatching(Path path) {
        timer.stop(); loadModel.setEnabled(false); browseModel.setEnabled(false);
        new SwingWorker<TrainingState, Void>() {
            @Override protected TrainingState doInBackground() throws Exception { return Checkpoint.load(path); }
            @Override protected void done() {
                loadModel.setEnabled(true); browseModel.setEnabled(true);
                try { TrainingState state = get(); watched = state.learner;
                    if (!busy) {
                        preview(state); rankings.identify(path); folder.setText(Trainer.directoryOf(path).toString());
                        refreshCheckpoints(Trainer.directoryOf(path)); checkpoints.setSelectedItem(path.toAbsolutePath().normalize());
                    }
                    modelLabel.setText(state.learner.learningMethod() + " - " + state.games.size() + " games"); modelLabel.setToolTipText(path.toString());
                    newGame(); tabs.setSelectedIndex(1); }
                catch (Exception e) { error(e.getCause() == null ? e : e.getCause()); }
            }
        }.execute();
    }

    public void preview(TrainingState state) {
        showRankings(state);
        updateResults(state.games, state.evaluations);
        if (!busy) seed.setValue(state.seed);
        insights.setData(state.insights); learnerKind.setSelectedItem(state.learner.kind());
        reviews.setData(state.reviews.summaries(), state.reviewEnabled);
        reviews.setLearningStatus(state.learner.outcomeStatus());
        diagnostics.setData(state.games, state.trainingMillis, state.learner.steps(), state.learner.outcomeStatus());
        details.setText(String.format("%,d moves observed   |   %,d learning updates   |   %d sessions   |   Seed %d",
                state.learner.steps(), state.learner.updates(), state.session, state.seed));
        watched = state.learner; overview.resetGame(); past.clear(); modelLabel.setText(state.learner.learningMethod() + " - " + state.games.size() + " games"); updateBoard();
        status.setText("Saved run - " + state.games.size() + " games across " + state.session + " sessions");
        progress.setMaximum(Math.max(1, state.games.size())); progress.setValue(state.games.size());
    }
    public void previewWatch() { tabs.setSelectedIndex(1); for (int i = 0; i < 60 && !board.gameOver(); i++) takeStep(); }
    public void previewInsights() { tabs.setSelectedIndex(0); resultViews.setSelectedIndex(1); }
    public void previewExampleInsights() { previewInsights(); knowledgeViews.setSelectedIndex(2); }
    public void previewReviews() { tabs.setSelectedIndex(0); resultViews.setSelectedIndex(2); }
    private void showRankings(TrainingState state) {
        rankings.setData(state.learner.rankings(),"Snapshot after " + String.format(java.util.Locale.ROOT,"%,d",state.games.size()) + " games — " + state.learner.learningMethod());
    }
    private void updateResults(List<TrainingState.GameResult> history, List<TrainingState.Evaluation> evaluations) {
        chart.setData(history, evaluations); distribution.setGames(history);
        totalValue.setText(String.format("%,d", history.size()));
        averageValue.setText(history.isEmpty() ? "--" : String.format("%,.0f", history.stream().skip(Math.max(0, history.size() - 100)).mapToLong(TrainingState.GameResult::score).average().orElse(0)));
        if (!evaluations.isEmpty()) {
            var e = evaluations.get(evaluations.size() - 1); evaluationValue.setText(String.format("%,.0f", e.mean())); baselineValue.setText(String.format("%,.0f", e.baseline()));
            evaluationValue.setToolTipText(String.format("Approximate 95%% interval: %.0f to %.0f; %d evaluation games", Math.max(0, e.mean() - e.margin95()), e.mean() + e.margin95(), e.scores().length));
        } else { evaluationValue.setText("--"); baselineValue.setText("--"); }
        tableModel.setRowCount(0);
        for (int i = history.size() - 1; i >= Math.max(0, history.size() - 200); i--) {
            var g = history.get(i); tableModel.addRow(new Object[]{g.game(), g.session(), g.score(), g.maxTile(), g.moves(), String.format("%.2f%%", g.epsilon() * 100), g.explorationReport().group().label(), g.explorationReport().recorded() ? g.explorationReport().deviations() : null});
        }
    }
    private void setSpeed(int level) {
        speedLevel = Math.max(0, Math.min(DELAYS.length - 1, level)); timer.setDelay(DELAYS[speedLevel]);
        int delay = DELAYS[speedLevel];
        speedLabel.setText(delay >= 1000 ? String.format(java.util.Locale.ROOT, "%.0f s per move", delay / 1000.0)
                : delay <= 1 ? "as fast as possible" : delay + " ms per move");
        slower.setEnabled(speedLevel > 0); faster.setEnabled(speedLevel < DELAYS.length - 1);
    }
    /** Explanations are recalculated only when someone can read them. */
    private boolean fastPlayback() { return timer.isRunning() && DELAYS[speedLevel] < 120; }
    private void playToEnd() {
        timer.stop();
        while (!board.gameOver()) { int action = pendingAction(); remember(action); overview.recordDecision(board, watched, action); board = board.step(Direction.at(action), spawnRandom); }
        updateBoard();
    }
    private void newGame() {
        timer.stop(); overview.resetGame(); past.clear(); long seed = ((Number) playSeed.getValue()).longValue();
        spawnRandom = new RandomSource(seed); actionRandom = new RandomSource(seed ^ 91); board = Board.start(spawnRandom); updateBoard();
    }
    private void takeStep() {
        if (board.gameOver()) { timer.stop(); updateBoard(); return; }
        int action = pendingAction(); remember(action);
        overview.recordDecision(board, watched, action);
        board = board.step(Direction.at(action), spawnRandom); if (board.gameOver()) timer.stop(); updateBoard();
    }
    private void remember(int action) {
        if (past.size() == HISTORY_LIMIT) past.removeFirst();
        past.addLast(new Position(board, spawnRandom.state(), actionRandom.state(), action, watched, overview.tally()));
    }
    private void stepBack() {
        Position p = past.pollLast(); if (p == null) return;
        board = p.board(); spawnRandom = new RandomSource(p.spawnState()); actionRandom = new RandomSource(p.actionState());
        decisionBoard = board; decisionLearner = p.learner(); nextAction = p.action(); overview.restore(p.tally());
        updateBoard();
    }
    private int pendingAction() {
        if (decisionBoard != board || decisionLearner != watched) {
            int mask = board.legalMask();
            nextAction = mask == 0 ? -1 : watched == null ? Learner.randomAction(mask, actionRandom) : watched.action(board, actionRandom);
            decisionBoard = board; decisionLearner = watched;
        }
        return nextAction;
    }
    private void updateBoard() {
        boardView.setBoard(board); playScore.setText(String.format("%,d", board.score())); playTile.setText(String.format("%,d", board.maxTile()));
        int mask = board.legalMask(), best = pendingAction();
        if (!fastPlayback() || board.gameOver()) explanation.showDecision(board, watched, best);
        overview.show(board, watched, best);
        playStatus.setText(board.gameOver() ? "Game over - no legal moves. " + board.moves() + " moves." : (timer.isRunning() ? "Playing" : "Paused") + " - " + board.moves() + " moves");
        play.setEnabled(!board.gameOver()); step.setEnabled(!board.gameOver()); back.setEnabled(!past.isEmpty());
    }
    private void error(Throwable error) {
        status.setText("Could not complete action: " + error.getMessage());
        JOptionPane.showMessageDialog(this, error.getMessage(), "2048 Lab", JOptionPane.ERROR_MESSAGE);
    }
    public static void show(Path checkpoint) {
        Theme.install();
        Workbench panel = new Workbench(); JFrame frame = new JFrame("2048 Learning Lab"); panel.window = frame;
        frame.setDefaultCloseOperation(WindowConstants.DO_NOTHING_ON_CLOSE); frame.setContentPane(panel);
        frame.setSize(1300, 920); frame.setMinimumSize(new Dimension(1120, 820)); frame.setLocationRelativeTo(null);
        frame.addWindowListener(new WindowAdapter() {
            @Override public void windowClosing(WindowEvent e) {
                panel.timer.stop();
                if (panel.busy) { panel.closeAfterSave = true; panel.stopRequested.set(true); panel.status.setText("Finishing the current game and saving before closing..."); }
                else frame.dispose();
            }
        });
        frame.setVisible(true);
        if (checkpoint != null) panel.loadForWatching(checkpoint);
    }
}
