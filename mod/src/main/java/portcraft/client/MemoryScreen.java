package portcraft.client;

import java.util.Arrays;
import java.util.Objects;
import java.util.function.IntConsumer;
import java.util.stream.IntStream;

import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import portcraft.server.Memory;
import portcraft.server.ServerKind;

/** La mémoire donnée à un serveur, avec ce qu'il en reste sur ce PC pour décider. */
final class MemoryScreen extends ColumnScreen {
	private static final int[] CHOICES = {1024, 2048, 4096, 6144, 8192};
	private static final int CHOICE = 58;
	private static final int REFRESH_TICKS = 60;

	private final ServerKind kind;
	private final IntConsumer choice;
	private int value;
	private Memory pc = Memory.now();
	private int ticks;
	private Object shown;

	/** @param choice reçoit la mémoire choisie, en mégaoctets, si le joueur valide */
	MemoryScreen(Screen parent, ServerKind kind, int current, IntConsumer choice) {
		super(ServerText.MEMORY_TITLE.get(), parent);
		this.kind = kind;
		this.choice = choice;
		value = bounded(current);
	}

	private int bounded(int memoryMb) {
		return Math.max(Memory.LEAST, Math.min(pc.most(), memoryMb));
	}

	@Override
	protected void fill() {
		shown = state();
		text(ServerText.MEMORY_ADDED.get(ServerText.size(Memory.realUse(value))));
		if (pc.total() > 0) text(ServerText.MEMORY_OF_PC.get(ServerText.size(pc.total()), ServerText.size(pc.free())).withStyle(ChatFormatting.GRAY));

		Button less = button(Text.literal("-"), 40, () -> choose(value - Memory.STEP));
		less.active = value > Memory.LEAST;
		Button now = button(Text.literal(ServerText.size(value)), 72, () -> { });
		now.active = false;
		Button more = button(Text.literal("+"), 40, () -> choose(value + Memory.STEP));
		more.active = value < pc.most();
		row(less, now, more);
		row(IntStream.of(CHOICES).filter(memoryMb -> memoryMb <= pc.most()).mapToObj(this::choice).toArray(Button[]::new));
		int suggested = pc.suggested(kind);
		button(ServerText.MEMORY_SUGGESTED.get(ServerText.size(suggested)), () -> choose(suggested)).active = value != suggested;

		if (LocalServers.busy()) text(ServerText.MEMORY_WHILE_RUNNING.get().withStyle(ChatFormatting.YELLOW));
		else text(ServerText.of(pc.advice(kind, value), kind));
		text(ServerText.MEMORY_NEXT_START.get().withStyle(ChatFormatting.GRAY));
		row(button(Text.DONE.get(), HALF, this::done), button(Text.CANCEL.get(), HALF, this::onClose));
	}

	private Button choice(int memoryMb) {
		Button button = button(Text.literal(ServerText.size(memoryMb)), CHOICE, () -> choose(memoryMb));
		button.active = value != memoryMb;
		return button;
	}

	private void choose(int memoryMb) {
		value = bounded(memoryMb);
		rebuildWidgets();
	}

	private void done() {
		choice.accept(value);
		onClose();
	}

	private Object state() {
		return Arrays.asList(ServerText.size(pc.free()), LocalServers.busy());
	}

	@Override
	public void tick() {
		if (++ticks % REFRESH_TICKS == 0) pc = Memory.now();
		if (!Objects.equals(shown, state())) rebuildWidgets();
	}
}
