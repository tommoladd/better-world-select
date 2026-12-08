package com.betterworldselect;

import java.awt.AlphaComposite;
import java.awt.BasicStroke;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.Window;
import java.awt.event.ComponentAdapter;
import java.awt.event.ComponentEvent;
import java.awt.event.ComponentListener;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Path2D;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.stream.Collectors;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.DefaultListModel;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JMenuItem;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JPopupMenu;
import javax.swing.JRadioButtonMenuItem;
import javax.swing.JScrollPane;
import javax.swing.JTextField;
import javax.swing.KeyStroke;
import javax.swing.ListCellRenderer;
import javax.swing.ListSelectionModel;
import javax.swing.ScrollPaneConstants;
import javax.swing.SwingUtilities;
import javax.swing.Timer;
import javax.swing.border.EmptyBorder;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import net.runelite.http.api.worlds.World;
import net.runelite.http.api.worlds.WorldRegion;
import net.runelite.http.api.worlds.WorldType;

/**
 * Borderless popup that sits over the game canvas and lets the player pick a world.
 * All methods must be called on the Swing EDT.
 */
class WorldSelectorWindow extends JDialog
{
	private static final int WINDOW_WIDTH = 660;
	private static final int MIN_HEIGHT = 480;
	private static final int MAX_HEIGHT = 720;
	private static final int MAX_BAR_PLAYERS = 2000;
	private static final int MAX_RECOMMENDED = 10;
	private static final double PLAYERS_COLUMN = 0.23;
	private static final double PING_COLUMN = 0.43;
	private static final double ACTIVITY_COLUMN = 0.56;
	private static final int CONTENT_INSET = 12;
	private static final int STAR_HIT_WIDTH = CONTENT_INSET + 22;
	private static final int COMBAT_TIMER_INTERVAL_MS = 250;
	private static final String HINT_TEXT = "Right-click a world to add a note";

	enum Tab
	{
		ALL("All worlds"),
		FAVOURITES("Favourites"),
		RECENT("Recent"),
		RECOMMENDED("Recommended");

		private final String label;

		Tab(String label)
		{
			this.label = label;
		}
	}

	enum SortKey
	{
		WORLD,
		PLAYERS,
		PING,
		ACTIVITY
	}

	/** View state carried over when the window is rebuilt, e.g. after a style change. */
	static final class ViewState
	{
		private final Tab tab;
		private final SortKey sortKey;
		private final boolean sortAscending;
		private final int selectedWorldId;
		private final String search;
		private final Point location;

		private ViewState(Tab tab, SortKey sortKey, boolean sortAscending, int selectedWorldId, String search, Point location)
		{
			this.tab = tab;
			this.sortKey = sortKey;
			this.sortAscending = sortAscending;
			this.selectedWorldId = selectedWorldId;
			this.search = search;
			this.location = location;
		}
	}

	private final BetterWorldSelectPlugin plugin;
	private final Window owner;
	private final Style style;
	private final boolean showRecommended;

	private final DefaultListModel<World> model = new DefaultListModel<>();
	// Styled components are created in the constructor: field initializers run before `style` is assigned
	private final WorldList list;
	private final SearchField searchField;
	private final CurrentWorldCard currentWorldCard;
	private final InfoBar recommendedInfo;
	private final ColumnHeader columnHeader;
	private final JLabel selectionLabel = new JLabel();
	private final JLabel hintLabel = new JLabel();
	private final SwitchButton switchButton;
	private final Map<Tab, TabButton> tabButtons = new EnumMap<>(Tab.class);
	private final JPanel filterBar = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
	private final AtomicBoolean pingRepaintQueued = new AtomicBoolean();
	/** Ticks the combat countdown while the window is open. */
	private final Timer combatTimer = new Timer(COMBAT_TIMER_INTERVAL_MS, e -> updateFooter());

	private Tab activeTab = Tab.ALL;
	private SortKey sortKey = SortKey.WORLD;
	private boolean sortAscending = true;
	private int hoverIndex = -1;
	private int selectedWorldId = -1;
	private boolean updatingList;
	private Set<Integer> favourites = Set.of();
	private Map<Integer, String> notes = new HashMap<>();
	private WorldFilter filter = new WorldFilter();

	/** Window position relative to the owner, so the popup follows the client when it is moved. */
	private Point ownerOffset;

	private final ComponentListener ownerListener = new ComponentAdapter()
	{
		@Override
		public void componentMoved(ComponentEvent e)
		{
			followOwner();
		}

		@Override
		public void componentResized(ComponentEvent e)
		{
			followOwner();
		}
	};

	WorldSelectorWindow(Window owner, BetterWorldSelectPlugin plugin, Style style, boolean showRecommended)
	{
		super(owner);
		this.owner = owner;
		this.plugin = plugin;
		this.style = style;
		this.showRecommended = showRecommended;

		list = new WorldList(model);
		searchField = new SearchField();
		currentWorldCard = new CurrentWorldCard();
		recommendedInfo = new InfoBar();
		columnHeader = new ColumnHeader();
		switchButton = new SwitchButton();

		setUndecorated(true);
		setModalityType(ModalityType.MODELESS);
		setDefaultCloseOperation(HIDE_ON_CLOSE);
		setTitle("World selector");

		JPanel root = new JPanel(new BorderLayout(0, style.sectionGap));
		root.setBackground(style.background);
		root.setBorder(BorderFactory.createCompoundBorder(
			BorderFactory.createLineBorder(style.border),
			new EmptyBorder(style.padding, style.padding, style.padding, style.padding)));

		root.add(buildHeader(), BorderLayout.NORTH);
		root.add(buildList(), BorderLayout.CENTER);
		root.add(buildFooter(), BorderLayout.SOUTH);
		setContentPane(root);

		getRootPane().registerKeyboardAction(e -> close(),
			KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0), JComponent.WHEN_IN_FOCUSED_WINDOW);
		getRootPane().registerKeyboardAction(e -> switchToSelected(),
			KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, 0), JComponent.WHEN_IN_FOCUSED_WINDOW);

		if (owner != null)
		{
			owner.addComponentListener(ownerListener);
		}
	}

	// ---- Lifecycle ---------------------------------------------------------------------------

	void open(Component canvas)
	{
		selectedWorldId = plugin.getCurrentWorldId();
		filter = plugin.getWorldFilter();
		filterBar.repaint();
		searchField.setText("");
		selectTab(Tab.ALL);

		int height = Math.max(MIN_HEIGHT, Math.min(MAX_HEIGHT, canvas.getHeight() - 16));
		setSize(WINDOW_WIDTH, height);

		Point canvasOnScreen = canvas.getLocationOnScreen();
		int x = canvasOnScreen.x + (canvas.getWidth() - WINDOW_WIDTH) / 2;
		int y = canvasOnScreen.y + Math.max(0, (canvas.getHeight() - height) / 2);
		setLocation(x, y);
		rememberOwnerOffset();

		refresh();
		setVisible(true);
		toFront();
		searchField.requestFocusInWindow();
		plugin.startPinging(this::onPingResult);
		combatTimer.start();
	}

	void close()
	{
		combatTimer.stop();
		plugin.stopPinging();
		setVisible(false);
	}

	void destroy()
	{
		combatTimer.stop();
		if (owner != null)
		{
			owner.removeComponentListener(ownerListener);
		}
		dispose();
	}

	ViewState captureState()
	{
		return new ViewState(activeTab, sortKey, sortAscending, selectedWorldId, searchField.getText(), getLocation());
	}

	/** Must be called after {@link #open}. */
	void restoreState(ViewState state)
	{
		sortKey = state.sortKey;
		sortAscending = state.sortAscending;
		selectedWorldId = state.selectedWorldId;
		searchField.setText(state.search);
		selectTab(state.tab == Tab.RECOMMENDED && !showRecommended ? Tab.ALL : state.tab);
		setLocation(state.location);
		rememberOwnerOffset();
	}

	/** Called on the ping thread after each result; coalesces updates onto the EDT. */
	private void onPingResult()
	{
		if (pingRepaintQueued.compareAndSet(false, true))
		{
			SwingUtilities.invokeLater(() ->
			{
				pingRepaintQueued.set(false);
				if (activeTab == Tab.RECOMMENDED || (sortKey == SortKey.PING && activeTab != Tab.RECENT))
				{
					// These views are ordered by ping, so re-sort as results arrive
					refresh();
				}
				else
				{
					list.repaint();
				}
				currentWorldCard.repaint();
			});
		}
	}

	private void rememberOwnerOffset()
	{
		if (owner != null)
		{
			ownerOffset = new Point(getX() - owner.getX(), getY() - owner.getY());
		}
	}

	private void followOwner()
	{
		if (isVisible() && ownerOffset != null)
		{
			setLocation(owner.getX() + ownerOffset.x, owner.getY() + ownerOffset.y);
		}
	}

	// ---- Layout ------------------------------------------------------------------------------

	private JComponent buildHeader()
	{
		JPanel header = new JPanel();
		header.setLayout(new BoxLayout(header, BoxLayout.Y_AXIS));
		header.setOpaque(false);

		int gap = style.sectionGap;
		header.add(fill(buildTitleBar()));
		header.add(Box.createVerticalStrut(gap));
		header.add(fill(currentWorldCard));
		header.add(Box.createVerticalStrut(gap));
		header.add(fill(searchField));
		header.add(Box.createVerticalStrut(gap));
		header.add(fill(buildTabs()));
		header.add(Box.createVerticalStrut(gap - 2));
		header.add(fill(buildFilterBar()));
		header.add(Box.createVerticalStrut(gap));
		header.add(fill(new Divider()));
		header.add(fill(recommendedInfo));
		header.add(Box.createVerticalStrut(6));
		header.add(fill(columnHeader));

		searchField.getDocument().addDocumentListener(new DocumentListener()
		{
			@Override
			public void insertUpdate(DocumentEvent e)
			{
				refresh();
			}

			@Override
			public void removeUpdate(DocumentEvent e)
			{
				refresh();
			}

			@Override
			public void changedUpdate(DocumentEvent e)
			{
				refresh();
			}
		});

		searchField.addActionListener(e -> switchToSelected());

		// Let the arrow keys move through the list while typing in the search box
		searchField.registerKeyboardAction(e -> moveSelection(1),
			KeyStroke.getKeyStroke(KeyEvent.VK_DOWN, 0), JComponent.WHEN_FOCUSED);
		searchField.registerKeyboardAction(e -> moveSelection(-1),
			KeyStroke.getKeyStroke(KeyEvent.VK_UP, 0), JComponent.WHEN_FOCUSED);

		return header;
	}

	private JComponent buildTitleBar()
	{
		JPanel bar = new JPanel(new BorderLayout());
		bar.setOpaque(false);

		JLabel title = new JLabel("World selector");
		title.setFont(style.titleFont);
		title.setForeground(style.title);
		bar.add(title, BorderLayout.WEST);

		JPanel actions = new JPanel(new FlowLayout(FlowLayout.RIGHT, 4, 0));
		actions.setOpaque(false);
		actions.add(new StyleButton());
		actions.add(new CloseButton(this::close));
		bar.add(actions, BorderLayout.EAST);

		// The window is undecorated, so the title bar doubles as the drag handle
		MouseAdapter drag = new MouseAdapter()
		{
			private Point pressOnScreen;
			private Point windowAtPress;

			@Override
			public void mousePressed(MouseEvent e)
			{
				pressOnScreen = e.getLocationOnScreen();
				windowAtPress = getLocation();
			}

			@Override
			public void mouseDragged(MouseEvent e)
			{
				if (pressOnScreen != null)
				{
					Point screen = e.getLocationOnScreen();
					setLocation(windowAtPress.x + screen.x - pressOnScreen.x, windowAtPress.y + screen.y - pressOnScreen.y);
					rememberOwnerOffset();
				}
			}
		};
		bar.addMouseListener(drag);
		bar.addMouseMotionListener(drag);
		title.addMouseListener(drag);
		title.addMouseMotionListener(drag);
		return bar;
	}

	private JComponent buildTabs()
	{
		JPanel tabs = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
		tabs.setOpaque(false);
		for (Tab tab : Tab.values())
		{
			if (tab == Tab.RECOMMENDED && !showRecommended)
			{
				continue;
			}
			TabButton button = new TabButton(tab, this::selectTab);
			tabButtons.put(tab, button);
			tabs.add(button);
			tabs.add(Box.createHorizontalStrut(style.tabStyle == Style.TabStyle.UNDERLINE ? 14 : 4));
		}
		return tabs;
	}

	private JComponent buildFilterBar()
	{
		filterBar.setOpaque(false);

		filterBar.add(new FilterChip("Members", null, "Members worlds only",
			() -> filter.members, () -> filter.members = !filter.members));
		filterBar.add(Box.createHorizontalStrut(4));
		filterBar.add(new FilterChip("Free", null, "Free-to-play worlds only",
			() -> filter.free, () -> filter.free = !filter.free));
		filterBar.add(new FilterSeparator());
		filterBar.add(new FilterChip("Safe", null, "Hide PvP, high risk, Deadman and Bounty Hunter worlds",
			() -> filter.safe, () -> filter.safe = !filter.safe));
		filterBar.add(Box.createHorizontalStrut(4));
		filterBar.add(new FilterChip("PvP", null, "PvP, high risk, Deadman and Bounty Hunter worlds only",
			() -> filter.pvp, () -> filter.pvp = !filter.pvp));
		filterBar.add(new FilterSeparator());

		boolean first = true;
		for (RegionFlag flag : RegionFlag.values())
		{
			if (!flag.isFilterable())
			{
				continue;
			}
			if (!first)
			{
				filterBar.add(Box.createHorizontalStrut(4));
			}
			first = false;
			filterBar.add(new FilterChip(null, flag, flag.getLabel(),
				() -> filter.regions.contains(flag),
				() ->
				{
					if (!filter.regions.remove(flag))
					{
						filter.regions.add(flag);
					}
				}));
		}
		return filterBar;
	}

	private void onFilterChanged()
	{
		plugin.saveWorldFilter(filter);
		filterBar.repaint();
		refresh();
	}

	private JComponent buildList()
	{
		list.setCellRenderer(new WorldRowRenderer());
		list.setFixedCellHeight(style.rowHeight + style.rowGap);
		list.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
		list.setBackground(style.background);
		list.setOpaque(true);

		list.addListSelectionListener(e ->
		{
			World selected = list.getSelectedValue();
			if (!updatingList && selected != null)
			{
				selectedWorldId = selected.getId();
				updateFooter();
			}
		});

		MouseAdapter mouse = new MouseAdapter()
		{
			@Override
			public void mousePressed(MouseEvent e)
			{
				int index = rowAt(e.getPoint());
				if (index < 0)
				{
					return;
				}

				World world = model.get(index);
				if (SwingUtilities.isRightMouseButton(e))
				{
					list.setSelectedIndex(index);
					showContextMenu(world, e.getX(), e.getY());
				}
				else if (e.getX() < STAR_HIT_WIDTH)
				{
					// Star column toggles the favourite instead of only selecting
					toggleFavourite(world);
				}
				else if (e.getClickCount() == 2)
				{
					switchToSelected();
				}
			}

			@Override
			public void mouseMoved(MouseEvent e)
			{
				setHoverIndex(rowAt(e.getPoint()));
			}

			@Override
			public void mouseExited(MouseEvent e)
			{
				setHoverIndex(-1);
			}
		};
		list.addMouseListener(mouse);
		list.addMouseMotionListener(mouse);

		JScrollPane scrollPane = new JScrollPane(list);
		scrollPane.setBorder(BorderFactory.createEmptyBorder());
		scrollPane.setViewportBorder(null);
		scrollPane.getViewport().setBackground(style.background);
		scrollPane.setBackground(style.background);
		scrollPane.setHorizontalScrollBarPolicy(ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
		scrollPane.getVerticalScrollBar().setUnitIncrement(style.rowHeight / 2);
		scrollPane.getVerticalScrollBar().setPreferredSize(new Dimension(8, 0));
		scrollPane.getVerticalScrollBar().setBackground(style.background);

		// Keep the column headings aligned with the rows when the scrollbar appears or disappears
		list.addComponentListener(new ComponentAdapter()
		{
			@Override
			public void componentResized(ComponentEvent e)
			{
				columnHeader.repaint();
			}
		});
		return scrollPane;
	}

	private JComponent buildFooter()
	{
		JPanel footer = new JPanel(new BorderLayout());
		footer.setOpaque(false);

		JPanel labels = new JPanel();
		labels.setLayout(new BoxLayout(labels, BoxLayout.Y_AXIS));
		labels.setOpaque(false);
		selectionLabel.setFont(style.bodyFont);
		selectionLabel.setForeground(style.textMuted);
		hintLabel.setText(HINT_TEXT);
		hintLabel.setFont(style.smallFont);
		hintLabel.setForeground(style.textDim);
		// BoxLayout caps components at their maximum size, which for a JLabel is its measured text width;
		// that measurement can come up a pixel short and clip the last character, so let them stretch
		for (JLabel label : List.of(selectionLabel, hintLabel))
		{
			label.setMaximumSize(new Dimension(Integer.MAX_VALUE, label.getPreferredSize().height));
		}
		labels.add(Box.createVerticalGlue());
		labels.add(selectionLabel);
		labels.add(Box.createVerticalStrut(2));
		labels.add(hintLabel);
		labels.add(Box.createVerticalGlue());

		// CENTER rather than WEST so the labels get all the width the button doesn't use and never clip
		footer.add(labels, BorderLayout.CENTER);
		footer.add(switchButton, BorderLayout.EAST);
		return footer;
	}

	private static JComponent fill(JComponent component)
	{
		component.setAlignmentX(Component.LEFT_ALIGNMENT);
		component.setMaximumSize(new Dimension(Integer.MAX_VALUE, component.getPreferredSize().height));
		return component;
	}

	// ---- Actions -----------------------------------------------------------------------------

	private void toggleFavourite(World world)
	{
		plugin.toggleFavourite(world.getId());
		favourites = plugin.getFavouriteWorlds();
		if (activeTab == Tab.FAVOURITES)
		{
			refresh();
		}
		else
		{
			list.repaint();
		}
	}

	private void showContextMenu(World world, int x, int y)
	{
		JPopupMenu menu = new JPopupMenu();
		boolean hasNote = notes.containsKey(world.getId());

		JMenuItem editNote = new JMenuItem(hasNote ? "Edit note…" : "Add note…");
		editNote.addActionListener(e -> editNote(world));
		menu.add(editNote);

		if (hasNote)
		{
			JMenuItem removeNote = new JMenuItem("Remove note");
			removeNote.addActionListener(e ->
			{
				plugin.setWorldNote(world.getId(), null);
				refresh();
			});
			menu.add(removeNote);
		}

		menu.addSeparator();
		JMenuItem favourite = new JMenuItem(favourites.contains(world.getId()) ? "Remove from favourites" : "Add to favourites");
		favourite.addActionListener(e -> toggleFavourite(world));
		menu.add(favourite);

		if (world.getId() != plugin.getCurrentWorldId())
		{
			JMenuItem switchTo = new JMenuItem("Switch to world " + world.getId());
			switchTo.setEnabled(plugin.getCombatCooldownRemainingMs() == 0);
			switchTo.addActionListener(e ->
			{
				selectedWorldId = world.getId();
				switchToSelected();
			});
			menu.add(switchTo);
		}

		menu.show(list, x, y);
	}

	private void editNote(World world)
	{
		Object result = JOptionPane.showInputDialog(this,
			"Note for world " + world.getId() + ":",
			"World note",
			JOptionPane.PLAIN_MESSAGE,
			null,
			null,
			notes.getOrDefault(world.getId(), ""));

		if (result != null)
		{
			plugin.setWorldNote(world.getId(), result.toString());
			refresh();
		}
	}

	private void showStyleMenu(Component invoker)
	{
		JPopupMenu menu = new JPopupMenu();
		WindowStyle current = plugin.getWindowStyle();
		for (WindowStyle option : WindowStyle.values())
		{
			JRadioButtonMenuItem item = new JRadioButtonMenuItem(option.toString(), option == current);
			item.addActionListener(e -> plugin.setWindowStyle(option));
			menu.add(item);
		}
		menu.show(invoker, 0, invoker.getHeight());
	}

	private void switchToSelected()
	{
		World selected = findWorld(BetterWorldSelectPlugin.worldsOrEmpty(plugin.getWorldResult()), selectedWorldId);
		if (selected == null || selected.getId() == plugin.getCurrentWorldId() || plugin.getCombatCooldownRemainingMs() > 0)
		{
			return;
		}
		plugin.switchWorld(selected);
		close();
	}

	// ---- State -------------------------------------------------------------------------------

	private void selectTab(Tab tab)
	{
		activeTab = tab;
		tabButtons.values().forEach(Component::repaint);
		columnHeader.repaint();
		refresh();
	}

	private void setSort(SortKey key)
	{
		if (sortKey == key)
		{
			sortAscending = !sortAscending;
		}
		else
		{
			sortKey = key;
			sortAscending = key != SortKey.PLAYERS;
		}
		columnHeader.repaint();
		refresh();
	}

	private void setHoverIndex(int index)
	{
		if (index != hoverIndex)
		{
			hoverIndex = index;
			list.repaint();
		}
	}

	private int rowAt(Point point)
	{
		int index = list.locationToIndex(point);
		if (index < 0)
		{
			return -1;
		}
		Rectangle bounds = list.getCellBounds(index, index);
		return bounds != null && bounds.contains(point) ? index : -1;
	}

	private void moveSelection(int delta)
	{
		if (model.isEmpty())
		{
			return;
		}
		int index = list.getSelectedIndex();
		int next = index < 0 ? 0 : Math.max(0, Math.min(model.size() - 1, index + delta));
		list.setSelectedIndex(next);
		list.ensureIndexIsVisible(next);
	}

	/**
	 * Rebuilds the visible list from the latest world data, current tab, filters, search text and sort.
	 */
	void refresh()
	{
		favourites = plugin.getFavouriteWorlds();
		notes = plugin.getWorldNotes();
		List<World> allWorlds = BetterWorldSelectPlugin.worldsOrEmpty(plugin.getWorldResult());
		World currentWorld = findWorld(allWorlds, plugin.getCurrentWorldId());
		currentWorldCard.setWorld(plugin.getCurrentWorldId(), currentWorld);
		updateRecommendedInfo(currentWorld);

		List<World> worlds = filterByTab(allWorlds, currentWorld).stream()
			.filter(w -> filter.matches(w, plugin.getRegionFlag(w)))
			.collect(Collectors.toList());

		String query = searchField.getText().trim().toLowerCase(Locale.ROOT);
		if (!query.isEmpty())
		{
			worlds = worlds.stream().filter(w -> matchesSearch(w, query)).collect(Collectors.toList());
		}

		updatingList = true;
		try
		{
			model.clear();
			worlds.forEach(model::addElement);

			list.clearSelection();
			for (int i = 0; i < model.size(); i++)
			{
				if (model.get(i).getId() == selectedWorldId)
				{
					list.setSelectedIndex(i);
					break;
				}
			}
		}
		finally
		{
			updatingList = false;
		}

		list.setEmptyMessage(allWorlds.isEmpty() ? "Loading worlds…" : emptyMessageFor(activeTab, !query.isEmpty(), filter.isActive()));
		updateFooter();
		list.repaint();
	}

	private void updateRecommendedInfo(World currentWorld)
	{
		boolean visible = activeTab == Tab.RECOMMENDED;
		if (visible)
		{
			String membership = currentWorld == null || currentWorld.getTypes().contains(WorldType.MEMBERS) ? "members" : "free";
			RegionFlag location = currentWorld != null ? plugin.getRegionFlag(currentWorld) : null;
			String where = location != null ? " in " + location.getLabel() : "";
			recommendedInfo.setText("The " + MAX_RECOMMENDED + " quietest standard " + membership + " worlds" + where
				+ ", fastest ping first. Standard means no PvP, Deadman, seasonal, skill total or other special worlds.");
		}

		if (recommendedInfo.isVisible() != visible)
		{
			recommendedInfo.setVisible(visible);
			revalidate();
		}
	}

	private List<World> filterByTab(List<World> worlds, World currentWorld)
	{
		switch (activeTab)
		{
			case FAVOURITES:
				return sorted(worlds.stream().filter(w -> favourites.contains(w.getId())).collect(Collectors.toList()));
			case RECENT:
			{
				// Most recently played first; sorting is not applied so the order stays meaningful
				List<World> recent = new ArrayList<>();
				for (int id : plugin.getRecentWorlds())
				{
					World world = findWorld(worlds, id);
					if (world != null)
					{
						recent.add(world);
					}
				}
				return recent;
			}
			case RECOMMENDED:
				return recommended(worlds, currentWorld);
			case ALL:
			default:
				return sorted(new ArrayList<>(worlds));
		}
	}

	/**
	 * The quietest standard worlds in the same location and membership as the current world,
	 * ordered fastest ping first (worlds not yet pinged go last, quietest first).
	 */
	private List<World> recommended(List<World> worlds, World currentWorld)
	{
		boolean members = currentWorld == null || currentWorld.getTypes().contains(WorldType.MEMBERS);
		RegionFlag location = currentWorld != null ? plugin.getRegionFlag(currentWorld) : null;

		int currentWorldId = plugin.getCurrentWorldId();
		return worlds.stream()
			.filter(w -> w.getId() != currentWorldId)
			.filter(WorldSelectorWindow::isStandardWorld)
			.filter(w -> w.getTypes().contains(WorldType.MEMBERS) == members)
			.filter(w -> location == null || plugin.getRegionFlag(w) == location)
			.filter(w -> w.getPlayers() >= 0 && w.getPlayers() < MAX_BAR_PLAYERS)
			.sorted(Comparator.comparingInt(World::getPlayers))
			.limit(MAX_RECOMMENDED)
			.sorted(Comparator.comparingInt(this::pingSortKey).thenComparingInt(World::getPlayers))
			.collect(Collectors.toList());
	}

	private static boolean isStandardWorld(World world)
	{
		for (WorldType type : world.getTypes())
		{
			if (type != WorldType.MEMBERS)
			{
				return false;
			}
		}
		return true;
	}

	private List<World> sorted(List<World> worlds)
	{
		Comparator<World> comparator;
		switch (sortKey)
		{
			case PLAYERS:
				comparator = Comparator.comparingInt(World::getPlayers);
				break;
			case PING:
				// Worlds without a ping yet always go last, whichever direction is chosen
				comparator = (a, b) ->
				{
					int pingA = pingSortKey(a);
					int pingB = pingSortKey(b);
					boolean unknownA = pingA == Integer.MAX_VALUE;
					boolean unknownB = pingB == Integer.MAX_VALUE;
					if (unknownA || unknownB)
					{
						return Boolean.compare(unknownA, unknownB);
					}
					return sortAscending ? Integer.compare(pingA, pingB) : Integer.compare(pingB, pingA);
				};
				worlds.sort(comparator.thenComparingInt(World::getId));
				return worlds;
			case ACTIVITY:
				comparator = Comparator.comparing(w -> activityText(w).toLowerCase(Locale.ROOT));
				break;
			case WORLD:
			default:
				comparator = Comparator.comparingInt(World::getId);
				break;
		}
		if (!sortAscending)
		{
			comparator = comparator.reversed();
		}
		worlds.sort(comparator.thenComparingInt(World::getId));
		return worlds;
	}

	private int pingSortKey(World world)
	{
		Integer ping = plugin.getPing(world.getId());
		return ping == null || ping < 0 ? Integer.MAX_VALUE : ping;
	}

	private boolean matchesSearch(World world, String query)
	{
		for (String token : query.split("\\s+"))
		{
			if (!matchesToken(world, token))
			{
				return false;
			}
		}
		return true;
	}

	private boolean matchesToken(World world, String token)
	{
		boolean members = world.getTypes().contains(WorldType.MEMBERS);
		if (token.equals("f2p") || token.equals("free"))
		{
			return !members;
		}
		if (token.equals("p2p") || token.equals("members"))
		{
			return members;
		}

		if (String.valueOf(world.getId()).startsWith(token))
		{
			return true;
		}
		if (world.getActivity() != null && world.getActivity().toLowerCase(Locale.ROOT).contains(token))
		{
			return true;
		}

		String note = notes.get(world.getId());
		if (note != null && note.toLowerCase(Locale.ROOT).contains(token))
		{
			return true;
		}

		RegionFlag flag = plugin.getRegionFlag(world);
		if (flag != null && (flag.getLabel().toLowerCase(Locale.ROOT).contains(token)
			|| flag.getShortLabel().toLowerCase(Locale.ROOT).equals(token)))
		{
			return true;
		}

		WorldRegion region = world.getRegion();
		if (region != null)
		{
			String name = region.name().replace('_', ' ').toLowerCase(Locale.ROOT);
			String alpha3 = region.getAlpha3() != null ? region.getAlpha3().toLowerCase(Locale.ROOT) : "";
			return name.contains(token) || alpha3.equals(token)
				|| (token.equals("uk") && region == WorldRegion.UNITED_KINGDOM);
		}
		return false;
	}

	private static String emptyMessageFor(Tab tab, boolean searching, boolean filtering)
	{
		if (searching)
		{
			return "No worlds match your search";
		}
		if (filtering)
		{
			return "No worlds match your filters";
		}
		switch (tab)
		{
			case FAVOURITES:
				return "Click the star next to a world to favourite it";
			case RECENT:
				return "Worlds you log in to will appear here";
			case RECOMMENDED:
				return "No recommendations right now";
			default:
				return "No worlds available";
		}
	}

	private void updateFooter()
	{
		World selected = findWorld(BetterWorldSelectPlugin.worldsOrEmpty(plugin.getWorldResult()), selectedWorldId);
		boolean isCurrent = selectedWorldId == plugin.getCurrentWorldId();
		long combatRemainingMs = plugin.getCombatCooldownRemainingMs();
		boolean inCombat = combatRemainingMs > 0;

		if (selected == null)
		{
			selectionLabel.setText("Select a world");
		}
		else if (isCurrent)
		{
			selectionLabel.setText("World " + selectedWorldId + " selected (current world)");
		}
		else
		{
			selectionLabel.setText("World " + selectedWorldId + " selected");
		}

		if (inCombat)
		{
			hintLabel.setText("You can't switch worlds until 10 seconds after combat");
			hintLabel.setForeground(style.danger);
		}
		else
		{
			hintLabel.setText(HINT_TEXT);
			hintLabel.setForeground(style.textDim);
		}

		// Round up so the countdown never shows 0s while still blocked
		switchButton.setCombatSecondsRemaining(inCombat ? (int) ((combatRemainingMs + 999) / 1000) : 0);
		switchButton.setEnabled(selected != null && !isCurrent && !inCombat);
	}

	private static World findWorld(List<World> worlds, int id)
	{
		for (World world : worlds)
		{
			if (world.getId() == id)
			{
				return world;
			}
		}
		return null;
	}

	private static String activityText(World world)
	{
		String activity = world.getActivity();
		return activity == null || activity.isEmpty() || activity.equals("-") ? "Any activity" : activity;
	}

	private static int playersColumnX(int width)
	{
		return (int) (width * PLAYERS_COLUMN);
	}

	private static int pingColumnX(int width)
	{
		return (int) (width * PING_COLUMN);
	}

	private static int activityColumnX(int width)
	{
		return (int) (width * ACTIVITY_COLUMN);
	}

	private static int centeredBaseline(FontMetrics fm, int top, int height)
	{
		return top + (height - fm.getHeight()) / 2 + fm.getAscent();
	}

	private static String ellipsize(String text, FontMetrics fm, int maxWidth)
	{
		if (fm.stringWidth(text) <= maxWidth)
		{
			return text;
		}
		String ellipsis = "…";
		int end = text.length();
		while (end > 0 && fm.stringWidth(text.substring(0, end) + ellipsis) > maxWidth)
		{
			end--;
		}
		return text.substring(0, end) + ellipsis;
	}

	/** Splits text into lines no wider than {@code maxWidth}. */
	private static List<String> wrap(String text, FontMetrics fm, int maxWidth)
	{
		List<String> lines = new ArrayList<>();
		StringBuilder line = new StringBuilder();
		for (String word : text.split(" "))
		{
			String candidate = line.length() == 0 ? word : line + " " + word;
			if (fm.stringWidth(candidate) > maxWidth && line.length() > 0)
			{
				lines.add(line.toString());
				line = new StringBuilder(word);
			}
			else
			{
				line = new StringBuilder(candidate);
			}
		}
		if (line.length() > 0)
		{
			lines.add(line.toString());
		}
		return lines;
	}

	/**
	 * Draws the world's flag vertically centred on {@code centerY}, falling back to the country code
	 * if the image is unavailable. Returns the width used.
	 */
	private int paintFlag(Graphics2D g, RegionFlag flag, int x, int centerY)
	{
		if (flag == null)
		{
			return 0;
		}

		BufferedImage image = flag.getImage();
		if (image != null)
		{
			g.drawImage(image, x, centerY - image.getHeight() / 2, null);
			return image.getWidth();
		}

		g.setFont(style.smallFont);
		FontMetrics fm = g.getFontMetrics();
		style.drawText(g, flag.getShortLabel(), x, centerY + (fm.getAscent() - fm.getDescent()) / 2, style.accentMuted);
		return fm.stringWidth(flag.getShortLabel());
	}

	private void paintStar(Graphics2D g, double cx, double cy, double radius, boolean filled)
	{
		Path2D star = Theme.star(cx, cy, radius);
		g.setColor(filled ? style.star : style.textDim);
		if (filled)
		{
			g.fill(star);
		}
		else
		{
			g.setStroke(new BasicStroke(1.2f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
			g.draw(star);
		}
	}

	/** Fills a panel-like area: rounded for modern styles, bevelled for the game style. */
	private void paintPanel(Graphics2D g, int width, int height, Color fill, boolean inset)
	{
		g.setColor(fill);
		if (style.buttonStyle == Style.ButtonStyle.BEVEL)
		{
			g.fillRect(0, 0, width, height);
			style.paintBevel(g, 0, 0, width, height, inset);
		}
		else
		{
			g.fill(style.roundRect(0, 0, width, height));
		}
	}

	// ---- Components --------------------------------------------------------------------------

	/** JList that paints a message when it has no rows. */
	private class WorldList extends JList<World>
	{
		private String emptyMessage = "";

		WorldList(DefaultListModel<World> model)
		{
			super(model);
		}

		void setEmptyMessage(String message)
		{
			emptyMessage = message;
		}

		@Override
		protected void paintComponent(Graphics g)
		{
			super.paintComponent(g);
			if (getModel().getSize() == 0)
			{
				Graphics2D g2 = (Graphics2D) g.create();
				try
				{
					style.applyHints(g2);
					g2.setFont(style.bodyFont);
					FontMetrics fm = g2.getFontMetrics();
					style.drawText(g2, emptyMessage, (getWidth() - fm.stringWidth(emptyMessage)) / 2, 40, style.textDim);
				}
				finally
				{
					g2.dispose();
				}
			}
		}
	}

	private class WorldRowRenderer extends JComponent implements ListCellRenderer<World>
	{
		private World world;
		private int index;
		private boolean selected;
		private boolean hovered;

		@Override
		public Component getListCellRendererComponent(JList<? extends World> list, World value, int index,
			boolean isSelected, boolean cellHasFocus)
		{
			this.world = value;
			this.index = index;
			this.selected = isSelected;
			this.hovered = index == hoverIndex;
			return this;
		}

		@Override
		protected void paintComponent(Graphics g)
		{
			if (world == null)
			{
				return;
			}

			Graphics2D g2 = (Graphics2D) g.create();
			try
			{
				style.applyHints(g2);
				int width = getWidth();
				int height = getHeight() - style.rowGap;
				int centerY = height / 2;

				paintBackground(g2, width, height);

				paintStar(g2, CONTENT_INSET + 7, centerY, 6.5, favourites.contains(world.getId()));

				// Flag + world number, members and free worlds in different colours like the native list
				int x = CONTENT_INSET + 22;
				int flagWidth = paintFlag(g2, plugin.getRegionFlag(world), x, centerY);
				x += flagWidth + (flagWidth > 0 ? 7 : 0);

				boolean members = world.getTypes().contains(WorldType.MEMBERS);
				g2.setFont(style.worldFont);
				FontMetrics worldFm = g2.getFontMetrics();
				String id = String.valueOf(world.getId());
				style.drawText(g2, id, x, centeredBaseline(worldFm, 0, height), members ? style.members : style.free);
				if (!members)
				{
					g2.setFont(style.smallFont);
					style.drawText(g2, "F2P", x + worldFm.stringWidth(id) + 6,
						centeredBaseline(g2.getFontMetrics(), 0, height) + 1, style.textDim);
				}

				int playersX = playersColumnX(width);
				int pingX = pingColumnX(width);
				int activityX = activityColumnX(width);

				paintPlayers(g2, playersX, Math.max(40, Math.min(style.barMaxWidth, pingX - playersX - 20)), height);
				paintPing(g2, plugin.getPing(world.getId()), pingX, height);
				paintActivity(g2, activityX, width - activityX - CONTENT_INSET, height);
			}
			finally
			{
				g2.dispose();
			}
		}

		private void paintBackground(Graphics2D g, int width, int height)
		{
			Color fill;
			if (selected)
			{
				fill = style.rowSelected;
			}
			else if (hovered)
			{
				fill = style.rowHover;
			}
			else
			{
				fill = style.rowAlt != null && index % 2 == 1 ? style.rowAlt : style.row;
			}

			g.setColor(fill);
			if (style.rowStyle == Style.RowStyle.CARD)
			{
				g.fill(style.roundRect(0, 0, width, height));
			}
			else
			{
				g.fillRect(0, 0, width, height);
				if (style.rowDividers)
				{
					g.setColor(style.divider);
					g.fillRect(0, height - 1, width, 1);
				}
			}

			if (selected && style.selectionBar != null)
			{
				g.setColor(style.selectionBar);
				g.fillRect(0, 0, 3, height);
			}
		}

		private void paintPlayers(Graphics2D g, int x, int barWidth, int height)
		{
			int players = world.getPlayers();
			g.setFont(style.bodyFont);
			FontMetrics fm = g.getFontMetrics();
			int textBottom = height / 2 + 1;
			style.drawText(g, players < 0 ? "Offline" : String.format(Locale.UK, "%,d", players), x, textBottom - fm.getDescent(), style.text);

			int barY = height / 2 + 5;
			int barHeight = style.barHeight;
			float barArc = style.arc > 0 ? barHeight : 0;
			g.setColor(style.barTrack);
			g.fill(new java.awt.geom.RoundRectangle2D.Float(x, barY, barWidth, barHeight, barArc, barArc));
			if (players > 0)
			{
				float fraction = Math.min(1f, players / (float) MAX_BAR_PLAYERS);
				g.setColor(style.populationColor(players));
				g.fill(new java.awt.geom.RoundRectangle2D.Float(x, barY, Math.max(barHeight, barWidth * fraction), barHeight, barArc, barArc));
			}
		}

		private void paintPing(Graphics2D g, Integer ping, int x, int height)
		{
			g.setFont(style.bodyFont);
			FontMetrics fm = g.getFontMetrics();
			int baseline = centeredBaseline(fm, 0, height);

			if (ping == null || ping < 0)
			{
				style.drawText(g, ping == null ? "…" : "—", x, baseline, style.textDim);
				return;
			}

			int dot = 7;
			g.setColor(style.pingColor(ping));
			g.fill(new Ellipse2D.Float(x, height / 2f - dot / 2f, dot, dot));
			style.drawText(g, ping + " ms", x + dot + 6, baseline, style.text);
		}

		private void paintActivity(Graphics2D g, int x, int maxWidth, int height)
		{
			g.setFont(style.bodyFont);
			FontMetrics activityFm = g.getFontMetrics();
			String activity = ellipsize(activityText(world), activityFm, maxWidth);
			// Dangerous worlds called out in red
			Color color = WorldFilter.isDangerous(world) ? style.danger : style.activity;

			String note = notes.get(world.getId());
			if (note == null)
			{
				style.drawText(g, activity, x, centeredBaseline(activityFm, 0, height), color);
				return;
			}

			style.drawText(g, activity, x, height / 2 + 1 - activityFm.getDescent(), color);
			g.setFont(style.noteFont);
			FontMetrics noteFm = g.getFontMetrics();
			style.drawText(g, ellipsize(note, noteFm, maxWidth), x, height / 2 + 3 + noteFm.getAscent(), style.note);
		}
	}

	private class CurrentWorldCard extends JComponent
	{
		private int worldId;
		private World world;

		CurrentWorldCard()
		{
			setPreferredSize(new Dimension(0, style.cardHeight));
		}

		void setWorld(int worldId, World world)
		{
			this.worldId = worldId;
			this.world = world;
			repaint();
		}

		@Override
		protected void paintComponent(Graphics g)
		{
			Graphics2D g2 = (Graphics2D) g.create();
			try
			{
				style.applyHints(g2);
				int width = getWidth();
				int height = getHeight();
				paintPanel(g2, width, height, style.surface, true);

				int inset = 14;
				g2.setFont(style.labelFont);
				FontMetrics labelFm = g2.getFontMetrics();
				int labelBaseline = height / 2 - 4;
				style.drawText(g2, style.label("Current world"), inset, labelBaseline, style.label);

				g2.setFont(style.cardTitleFont);
				FontMetrics titleFm = g2.getFontMetrics();
				int baseline = labelBaseline + labelFm.getDescent() + 4 + titleFm.getAscent();
				int x = inset;
				if (world != null)
				{
					int flagWidth = paintFlag(g2, plugin.getRegionFlag(world), x, baseline - (titleFm.getAscent() - titleFm.getDescent()) / 2);
					x += flagWidth + (flagWidth > 0 ? 8 : 0);
				}

				g2.setFont(style.cardTitleFont);
				style.drawText(g2, worldId > 0 ? "World " + worldId : "Unknown world", x, baseline, style.accent);

				if (world != null)
				{
					paintInfo(g2, width - inset, baseline);
				}
			}
			finally
			{
				g2.dispose();
			}
		}

		private void paintInfo(Graphics2D g, int right, int baseline)
		{
			boolean members = world.getTypes().contains(WorldType.MEMBERS);
			StringBuilder info = new StringBuilder(members ? "Members" : "Free")
				.append(" · ")
				.append(world.getPlayers() < 0 ? "Offline" : String.format(Locale.UK, "%,d players", world.getPlayers()));
			Integer ping = plugin.getPing(world.getId());
			if (ping != null && ping >= 0)
			{
				info.append(" · ").append(ping).append(" ms");
			}

			g.setFont(style.bodyFont);
			FontMetrics fm = g.getFontMetrics();
			int infoX = right - fm.stringWidth(info.toString());
			style.drawText(g, info.toString(), infoX, baseline, style.textMuted);
			if (members)
			{
				g.setColor(style.star);
				g.fill(Theme.star(infoX - 10, baseline - (fm.getAscent() - fm.getDescent()) / 2.0, 5.5));
			}
		}
	}

	/** Explains the Recommended tab; only visible while that tab is active. */
	private class InfoBar extends JComponent
	{
		private List<String> lines = List.of();
		private String text = "";

		InfoBar()
		{
			setVisible(false);
		}

		void setText(String text)
		{
			if (!text.equals(this.text))
			{
				this.text = text;
				lines = List.of();
				revalidate();
				repaint();
			}
		}

		private List<String> lines(int width)
		{
			if (lines.isEmpty() && width > 0)
			{
				lines = wrap(text, getFontMetrics(style.smallFont), width - 16);
			}
			return lines;
		}

		@Override
		public Dimension getPreferredSize()
		{
			FontMetrics fm = getFontMetrics(style.smallFont);
			int width = getParent() != null ? getParent().getWidth() : WINDOW_WIDTH;
			int count = Math.max(1, wrap(text, fm, width - 16).size());
			return new Dimension(0, count * fm.getHeight() + 16);
		}

		@Override
		public Dimension getMaximumSize()
		{
			return new Dimension(Integer.MAX_VALUE, getPreferredSize().height);
		}

		@Override
		public void setBounds(int x, int y, int width, int height)
		{
			if (width != getWidth())
			{
				lines = List.of();
			}
			super.setBounds(x, y, width, height);
		}

		@Override
		protected void paintComponent(Graphics g)
		{
			Graphics2D g2 = (Graphics2D) g.create();
			try
			{
				style.applyHints(g2);
				g2.setFont(style.smallFont);
				FontMetrics fm = g2.getFontMetrics();
				int y = 8 + fm.getAscent();
				for (String line : lines(getWidth()))
				{
					style.drawText(g2, line, 0, y, style.textMuted);
					y += fm.getHeight();
				}
			}
			finally
			{
				g2.dispose();
			}
		}
	}

	private class SearchField extends JTextField
	{
		private static final String PLACEHOLDER = "Search world, activity, region or note…";

		SearchField()
		{
			setOpaque(false);
			setFont(style.bodyFont);
			setForeground(style.text);
			setCaretColor(style.text);
			setSelectionColor(style.rowSelected);
			setSelectedTextColor(style.text);
			int vertical = Math.max(8, style.sectionGap);
			setBorder(new EmptyBorder(vertical, 36, vertical, 12));
		}

		@Override
		protected void paintComponent(Graphics g)
		{
			Graphics2D g2 = (Graphics2D) g.create();
			try
			{
				style.applyHints(g2);
				if (style.buttonStyle == Style.ButtonStyle.BEVEL)
				{
					g2.setColor(style.inputBackground);
					g2.fillRect(0, 0, getWidth(), getHeight());
					style.paintBevel(g2, 0, 0, getWidth(), getHeight(), true);
				}
				else
				{
					java.awt.Shape shape = style.roundRect(0.5f, 0.5f, getWidth() - 1, getHeight() - 1);
					g2.setColor(style.inputBackground);
					g2.fill(shape);
					g2.setColor(hasFocus() ? style.focusBorder : style.border);
					g2.draw(shape);
				}

				// Magnifying glass
				int cy = getHeight() / 2;
				g2.setColor(style.textDim);
				g2.setStroke(new BasicStroke(1.5f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
				g2.drawOval(13, cy - 6, 10, 10);
				g2.drawLine(21, cy + 2, 25, cy + 6);

				if (getText().isEmpty())
				{
					g2.setFont(getFont());
					FontMetrics fm = g2.getFontMetrics();
					style.drawText(g2, PLACEHOLDER, getInsets().left, centeredBaseline(fm, 0, getHeight()), style.textDim);
				}
			}
			finally
			{
				g2.dispose();
			}
			super.paintComponent(g);
		}
	}

	private class TabButton extends JComponent
	{
		private final Tab tab;
		private boolean hovered;

		TabButton(Tab tab, Consumer<Tab> onSelect)
		{
			this.tab = tab;
			setFont(style.bodyFont);
			setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
			FontMetrics fm = getFontMetrics(getFont());
			int iconWidth = tab == Tab.FAVOURITES ? 16 : 0;
			int padding = style.tabStyle == Style.TabStyle.UNDERLINE ? 2 : 24;
			setPreferredSize(new Dimension(fm.stringWidth(tab.label) + iconWidth + padding, style.tabHeight));

			addMouseListener(new MouseAdapter()
			{
				@Override
				public void mousePressed(MouseEvent e)
				{
					onSelect.accept(tab);
				}

				@Override
				public void mouseEntered(MouseEvent e)
				{
					hovered = true;
					repaint();
				}

				@Override
				public void mouseExited(MouseEvent e)
				{
					hovered = false;
					repaint();
				}
			});
		}

		@Override
		protected void paintComponent(Graphics g)
		{
			Graphics2D g2 = (Graphics2D) g.create();
			try
			{
				style.applyHints(g2);
				boolean active = activeTab == tab;
				boolean underline = style.tabStyle == Style.TabStyle.UNDERLINE;
				int width = getWidth();
				int height = getHeight();

				if (underline)
				{
					if (active)
					{
						g2.setColor(style.accent);
						g2.fillRect(0, height - 2, width, 2);
					}
				}
				else if (active)
				{
					paintPanel(g2, width, height, style.tabSelected, false);
				}
				else if (hovered)
				{
					g2.setColor(style.rowHover);
					g2.fill(style.roundRect(0, 0, width, height));
				}

				Color color = active ? style.tabSelectedText : hovered ? style.text : style.textMuted;
				int x = underline ? 1 : 12;
				if (tab == Tab.FAVOURITES)
				{
					g2.setColor(color);
					g2.setStroke(new BasicStroke(1.2f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
					g2.draw(Theme.star(x + 5, height / 2.0 - (underline ? 1 : 0), 5.5));
					x += 16;
				}

				g2.setFont(getFont());
				FontMetrics fm = g2.getFontMetrics();
				style.drawText(g2, tab.label, x, centeredBaseline(fm, 0, height) - (underline ? 1 : 0), color);
			}
			finally
			{
				g2.dispose();
			}
		}
	}

	/** Toggle chip in the filter bar, showing either a text label or a flag. */
	private class FilterChip extends JComponent
	{
		private final String text;
		private final RegionFlag flag;
		private final BooleanSupplier selected;
		private boolean hovered;

		FilterChip(String text, RegionFlag flag, String tooltip, BooleanSupplier selected, Runnable toggle)
		{
			this.text = text;
			this.flag = flag;
			this.selected = selected;
			setFont(style.labelFont);
			setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
			setToolTipText(tooltip);

			int width = text != null ? getFontMetrics(getFont()).stringWidth(text) + 20 : 32;
			setPreferredSize(new Dimension(width, 28));

			addMouseListener(new MouseAdapter()
			{
				@Override
				public void mousePressed(MouseEvent e)
				{
					toggle.run();
					onFilterChanged();
				}

				@Override
				public void mouseEntered(MouseEvent e)
				{
					hovered = true;
					repaint();
				}

				@Override
				public void mouseExited(MouseEvent e)
				{
					hovered = false;
					repaint();
				}
			});
		}

		@Override
		protected void paintComponent(Graphics g)
		{
			Graphics2D g2 = (Graphics2D) g.create();
			try
			{
				style.applyHints(g2);
				boolean active = selected.getAsBoolean();
				int width = getWidth();
				int height = getHeight();

				if (style.buttonStyle == Style.ButtonStyle.BEVEL)
				{
					g2.setColor(active ? style.chipSelected : hovered ? style.rowHover : style.row);
					g2.fillRect(0, 0, width, height);
					style.paintBevel(g2, 0, 0, width, height, active);
				}
				else
				{
					java.awt.Shape shape = style.roundRect(0.5f, 0.5f, width - 1, height - 1);
					if (active || hovered)
					{
						g2.setColor(active ? style.chipSelected : style.rowHover);
						g2.fill(shape);
					}
					g2.setColor(active ? style.chipSelectedBorder : style.border);
					g2.draw(shape);
				}

				if (text != null)
				{
					g2.setFont(getFont());
					FontMetrics fm = g2.getFontMetrics();
					style.drawText(g2, text, (width - fm.stringWidth(text)) / 2, centeredBaseline(fm, 0, height),
						active ? style.chipSelectedText : style.textMuted);
					return;
				}

				if (!active)
				{
					// Dim unselected flags so the selected ones stand out
					g2.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, hovered ? 0.85f : 0.5f));
				}
				BufferedImage image = flag.getImage();
				if (image != null)
				{
					g2.drawImage(image, (width - image.getWidth()) / 2, (height - image.getHeight()) / 2, null);
				}
				else
				{
					g2.setFont(style.smallFont);
					FontMetrics fm = g2.getFontMetrics();
					String label = flag.getShortLabel();
					style.drawText(g2, label, (width - fm.stringWidth(label)) / 2, centeredBaseline(fm, 0, height), style.textMuted);
				}
			}
			finally
			{
				g2.dispose();
			}
		}
	}

	private class FilterSeparator extends JComponent
	{
		FilterSeparator()
		{
			setPreferredSize(new Dimension(15, 28));
		}

		@Override
		protected void paintComponent(Graphics g)
		{
			g.setColor(style.divider);
			g.fillRect(getWidth() / 2, 5, 1, getHeight() - 10);
		}
	}

	private class ColumnHeader extends JComponent
	{
		ColumnHeader()
		{
			setFont(style.labelFont);
			setPreferredSize(new Dimension(0, 26));
			setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
			setToolTipText("Click a heading to sort");
			addMouseListener(new MouseAdapter()
			{
				@Override
				public void mousePressed(MouseEvent e)
				{
					if (!isSortable())
					{
						return;
					}
					int width = rowWidth();
					if (e.getX() >= activityColumnX(width))
					{
						setSort(SortKey.ACTIVITY);
					}
					else if (e.getX() >= pingColumnX(width))
					{
						setSort(SortKey.PING);
					}
					else if (e.getX() >= playersColumnX(width))
					{
						setSort(SortKey.PLAYERS);
					}
					else
					{
						setSort(SortKey.WORLD);
					}
				}
			});
		}

		private boolean isSortable()
		{
			return activeTab != Tab.RECENT && activeTab != Tab.RECOMMENDED;
		}

		private int rowWidth()
		{
			return list.getWidth() > 0 ? list.getWidth() : getWidth();
		}

		@Override
		protected void paintComponent(Graphics g)
		{
			Graphics2D g2 = (Graphics2D) g.create();
			try
			{
				style.applyHints(g2);
				g2.setFont(getFont());
				FontMetrics fm = g2.getFontMetrics();
				int width = rowWidth();
				int baseline = centeredBaseline(fm, 0, getHeight());
				boolean sortable = isSortable();

				paintHeading(g2, fm, "World", CONTENT_INSET, baseline, sortable && sortKey == SortKey.WORLD);
				paintHeading(g2, fm, "Players", playersColumnX(width), baseline, sortable && sortKey == SortKey.PLAYERS);
				paintHeading(g2, fm, "Ping", pingColumnX(width), baseline, sortable && sortKey == SortKey.PING);
				paintHeading(g2, fm, "Activity", activityColumnX(width), baseline, sortable && sortKey == SortKey.ACTIVITY);
			}
			finally
			{
				g2.dispose();
			}
		}

		private void paintHeading(Graphics2D g, FontMetrics fm, String text, int x, int baseline, boolean active)
		{
			String label = style.label(text);
			Color color = active ? style.accent : style.label;
			style.drawText(g, label, x, baseline, color);
			if (active)
			{
				int ax = x + fm.stringWidth(label) + 5;
				int ay = baseline - (fm.getAscent() - fm.getDescent()) / 2;
				Path2D arrow = new Path2D.Float();
				if (sortAscending)
				{
					arrow.moveTo(ax, ay + 2);
					arrow.lineTo(ax + 7, ay + 2);
					arrow.lineTo(ax + 3.5, ay - 2);
				}
				else
				{
					arrow.moveTo(ax, ay - 2);
					arrow.lineTo(ax + 7, ay - 2);
					arrow.lineTo(ax + 3.5, ay + 2);
				}
				arrow.closePath();
				g.setColor(color);
				g.fill(arrow);
			}
		}
	}

	private class Divider extends JComponent
	{
		Divider()
		{
			setPreferredSize(new Dimension(0, 1));
		}

		@Override
		protected void paintComponent(Graphics g)
		{
			g.setColor(style.divider);
			g.fillRect(0, 0, getWidth(), 1);
		}
	}

	/** Small icon button to hover-highlight, used for the title bar actions. */
	private abstract class IconButton extends JComponent
	{
		protected boolean hovered;

		IconButton(String tooltip)
		{
			setPreferredSize(new Dimension(26, 26));
			setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
			setToolTipText(tooltip);
			addMouseListener(new MouseAdapter()
			{
				@Override
				public void mouseClicked(MouseEvent e)
				{
					onClick();
				}

				@Override
				public void mouseEntered(MouseEvent e)
				{
					hovered = true;
					repaint();
				}

				@Override
				public void mouseExited(MouseEvent e)
				{
					hovered = false;
					repaint();
				}
			});
		}

		abstract void onClick();

		abstract void paintIcon(Graphics2D g, Color color);

		@Override
		protected void paintComponent(Graphics g)
		{
			Graphics2D g2 = (Graphics2D) g.create();
			try
			{
				style.applyHints(g2);
				if (hovered)
				{
					g2.setColor(style.rowHover);
					g2.fill(style.roundRect(0, 0, getWidth(), getHeight()));
				}
				g2.setStroke(new BasicStroke(1.5f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
				paintIcon(g2, hovered ? style.text : style.textMuted);
			}
			finally
			{
				g2.dispose();
			}
		}
	}

	private class StyleButton extends IconButton
	{
		StyleButton()
		{
			super("Change style");
		}

		@Override
		void onClick()
		{
			showStyleMenu(this);
		}

		@Override
		void paintIcon(Graphics2D g, Color color)
		{
			// Three swatches hinting at the palette
			int c = getWidth() / 2;
			g.setColor(style.accent);
			g.fill(new Ellipse2D.Float(c - 7, c - 5, 7, 7));
			g.setColor(style.good);
			g.fill(new Ellipse2D.Float(c, c - 5, 7, 7));
			g.setColor(style.bad);
			g.fill(new Ellipse2D.Float(c - 3.5f, c + 1, 7, 7));
		}
	}

	private class CloseButton extends IconButton
	{
		private final Runnable onClose;

		CloseButton(Runnable onClose)
		{
			super("Close (Esc)");
			this.onClose = onClose;
		}

		@Override
		void onClick()
		{
			onClose.run();
		}

		@Override
		void paintIcon(Graphics2D g, Color color)
		{
			g.setColor(color);
			int c = getWidth() / 2;
			int r = 5;
			g.drawLine(c - r, c - r, c + r, c + r);
			g.drawLine(c + r, c - r, c - r, c + r);
		}
	}

	private class SwitchButton extends JComponent
	{
		private static final String LABEL = "Switch world";
		private boolean hovered;
		private int combatSecondsRemaining;

		SwitchButton()
		{
			setFont(style.buttonFont);
			setPreferredSize(new Dimension(style.buttonWidth, style.buttonHeight));
			setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
			addMouseListener(new MouseAdapter()
			{
				@Override
				public void mouseClicked(MouseEvent e)
				{
					if (isEnabled())
					{
						switchToSelected();
					}
				}

				@Override
				public void mouseEntered(MouseEvent e)
				{
					hovered = true;
					repaint();
				}

				@Override
				public void mouseExited(MouseEvent e)
				{
					hovered = false;
					repaint();
				}
			});
		}

		void setCombatSecondsRemaining(int seconds)
		{
			if (seconds != combatSecondsRemaining)
			{
				combatSecondsRemaining = seconds;
				setToolTipText(seconds > 0 ? "You can't switch worlds until 10 seconds after combat" : null);
				repaint();
			}
		}

		@Override
		public void setEnabled(boolean enabled)
		{
			if (enabled != isEnabled())
			{
				super.setEnabled(enabled);
				setCursor(Cursor.getPredefinedCursor(enabled ? Cursor.HAND_CURSOR : Cursor.DEFAULT_CURSOR));
				repaint();
			}
		}

		@Override
		protected void paintComponent(Graphics g)
		{
			Graphics2D g2 = (Graphics2D) g.create();
			try
			{
				style.applyHints(g2);
				if (combatSecondsRemaining > 0)
				{
					paintCombatState(g2);
					return;
				}

				boolean enabled = isEnabled();
				Color fill = !enabled ? style.buttonDisabled : hovered ? style.buttonHover : style.button;
				paintPanel(g2, getWidth(), getHeight(), fill, false);

				g2.setFont(getFont());
				FontMetrics fm = g2.getFontMetrics();
				int arrowWidth = 12;
				int gap = 8;
				int contentWidth = fm.stringWidth(LABEL) + gap + arrowWidth;
				int x = (getWidth() - contentWidth) / 2;
				int baseline = centeredBaseline(fm, 0, getHeight());
				Color color = !enabled ? style.buttonDisabledText
					: style.buttonStyle == Style.ButtonStyle.BEVEL && hovered ? Color.WHITE : style.buttonText;
				style.drawText(g2, LABEL, x, baseline, color);

				// Arrow drawn as lines so it doesn't depend on the font having a glyph for it
				int ax = x + fm.stringWidth(LABEL) + gap;
				int ay = getHeight() / 2;
				g2.setColor(color);
				g2.setStroke(new BasicStroke(1.8f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
				g2.drawLine(ax, ay, ax + arrowWidth, ay);
				g2.drawLine(ax + arrowWidth - 4, ay - 4, ax + arrowWidth, ay);
				g2.drawLine(ax + arrowWidth - 4, ay + 4, ax + arrowWidth, ay);
			}
			finally
			{
				g2.dispose();
			}
		}

		/** Red, clearly-blocked button with crossed swords and a countdown. */
		private void paintCombatState(Graphics2D g)
		{
			int width = getWidth();
			int height = getHeight();
			if (style.buttonStyle == Style.ButtonStyle.BEVEL)
			{
				g.setColor(style.combatBackground);
				g.fillRect(0, 0, width, height);
				style.paintBevel(g, 0, 0, width, height, true);
			}
			else
			{
				java.awt.Shape shape = style.roundRect(0.75f, 0.75f, width - 1.5f, height - 1.5f);
				g.setColor(style.combatBackground);
				g.fill(shape);
				g.setColor(style.danger);
				g.setStroke(new BasicStroke(1.5f));
				g.draw(shape);
			}

			String label = "In combat · " + combatSecondsRemaining + "s";
			g.setFont(getFont());
			FontMetrics fm = g.getFontMetrics();
			int iconSize = 12;
			int gap = 8;
			int x = (width - (iconSize + gap + fm.stringWidth(label))) / 2;
			int cy = height / 2;

			// Crossed swords
			g.setColor(style.danger);
			g.setStroke(new BasicStroke(1.8f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
			g.drawLine(x, cy - iconSize / 2, x + iconSize, cy + iconSize / 2);
			g.drawLine(x + iconSize, cy - iconSize / 2, x, cy + iconSize / 2);
			g.drawLine(x + 1, cy + iconSize / 2 - 4, x + 4, cy + iconSize / 2 - 1);
			g.drawLine(x + iconSize - 1, cy + iconSize / 2 - 4, x + iconSize - 4, cy + iconSize / 2 - 1);

			style.drawText(g, label, x + iconSize + gap, centeredBaseline(fm, 0, height), style.danger);
		}
	}
}
