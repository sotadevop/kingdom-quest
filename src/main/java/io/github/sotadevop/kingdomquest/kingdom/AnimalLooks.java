package io.github.sotadevop.kingdomquest.kingdom;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import net.minecraft.core.Holder;
import net.minecraft.core.Registry;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.util.StringRepresentable;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.util.ProblemReporter;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.storage.TagValueInput;
import net.minecraft.world.level.storage.TagValueOutput;

/**
 * The vanilla looks of an animal that the lord can pick (user, 2026-12-13: "call the horse Rolli and make it a brown
 * one"). Vanilla keeps each look as a data component named after the animal, such as {@code horse/variant},
 * {@code cat/variant}, {@code sheep/color} or {@code wolf/collar}; every one of those the animal carries is a part he
 * can change. The choices come from the value itself (an enum's constants) or from its registry (cat, wolf, pig, cow,
 * chicken and frog variants), sorted by name, so the server and the client list them in the same order and an index
 * is enough to send. Sounds and sizes are not looks and are left out.
 */
public final class AnimalLooks {
	private AnimalLooks() {
	}

	/** One part of an animal's look and its choices, in a fixed order. */
	public record Part(DataComponentType<?> type, String id, List<Object> options) {
		/** Which choice the animal has now, or -1. */
		public int index(Entity e) {
			Object now = this.type == null ? markings(e) : e.get(this.type);
			for (int i = 0; i < this.options.size(); i++) {
				if (same(this.options.get(i), now)) {
					return i;
				}
			}
			return -1;
		}

		/** The choice's name for the picker. */
		public String label(int i) {
			return AnimalLooks.label(this.options.get(i));
		}
	}

	/** The parts of this animal's look, the body's colour or variant first. */
	public static List<Part> parts(Entity e) {
		Identifier kind = BuiltInRegistries.ENTITY_TYPE.getKey(e.getType());
		String prefix = kind.getPath() + "/";
		List<Part> out = new ArrayList<>();
		for (DataComponentType<?> type : BuiltInRegistries.DATA_COMPONENT_TYPE) {
			Identifier id = BuiltInRegistries.DATA_COMPONENT_TYPE.getKey(type);
			if (id == null || !id.getNamespace().equals("minecraft") || !id.getPath().startsWith(prefix)
					|| id.getPath().contains("sound") || id.getPath().contains("size")) {
				continue;
			}
			Object now = e.get(type);
			if (now == null) {
				continue;
			}
			List<Object> options = options(e.registryAccess(), now);
			if (options.size() > 1) {
				out.add(new Part(type, id.toString(), options));
			}
		}
		out.sort(Comparator.comparing((Part p) -> p.id().endsWith("collar")).thenComparing(Part::id));
		if (e.getType() == EntityType.HORSE) {
			// the white markings (socks, spots) are no component: they ride in the saved variant number
			out.add(new Part(null, MARKINGS, List.of(0, 1, 2, 3, 4)));
		}
		return out;
	}

	/** The part with this id, or null. */
	public static Part part(Entity e, String id) {
		for (Part p : parts(e)) {
			if (p.id().equals(id)) {
				return p;
			}
		}
		return null;
	}

	/** Gives the animal choice {@code i} of the part; false when there is no such choice. */
	public static boolean apply(Entity e, Part part, int i) {
		if (i < 0 || i >= part.options().size()) {
			return false;
		}
		set(e, part.type(), part.options().get(i));
		return true;
	}

	@SuppressWarnings("unchecked")
	private static <T> void set(Entity e, DataComponentType<T> type, Object value) {
		if (type == null) {
			setMarkings(e, (Integer) value);
			return;
		}
		e.setComponent(type, (T) value);
	}

	/** The horse's markings part (not a vanilla component id). */
	public static final String MARKINGS = "kingdomquest:horse/markings";
	private static final String[] MARKING_NAMES = {"None", "White socks", "White field", "White dots", "Black dots"};

	/** A horse's markings, 0 to 4, as saved with it (vanilla packs them over the coat: coat + markings * 256). */
	private static int markings(Entity e) {
		TagValueOutput out = TagValueOutput.createWithContext(ProblemReporter.DISCARDING, e.registryAccess());
		e.saveWithoutId(out);
		return out.buildResult().getIntOr("Variant", 0) >> 8 & 0xFF;
	}

	private static void setMarkings(Entity e, int m) {
		TagValueOutput out = TagValueOutput.createWithContext(ProblemReporter.DISCARDING, e.registryAccess());
		e.saveWithoutId(out);
		CompoundTag tag = out.buildResult();
		tag.putInt("Variant", tag.getIntOr("Variant", 0) & 0xFF | m << 8);
		e.load(TagValueInput.create(ProblemReporter.DISCARDING, e.registryAccess(), tag));
	}

	private static List<Object> options(RegistryAccess access, Object now) {
		List<Object> out = new ArrayList<>();
		if (now instanceof Enum<?> en) {
			for (Object c : en.getDeclaringClass().getEnumConstants()) {
				out.add(c);
			}
		} else if (now instanceof Holder<?> h && h.unwrapKey().isPresent()) {
			ResourceKey<Registry<Object>> reg = ResourceKey.createRegistryKey(h.unwrapKey().get().registry());
			access.lookup(reg).ifPresent(r -> r.listElements()
					.sorted(Comparator.comparing((Holder.Reference<Object> ref) -> ref.key().identifier().toString()))
					.forEach(out::add));
		}
		return out;
	}

	private static boolean same(Object a, Object b) {
		if (a instanceof Holder<?> ha && b instanceof Holder<?> hb) {
			return ha.unwrapKey().equals(hb.unwrapKey());
		}
		return a.equals(b);
	}

	private static String label(Object o) {
		if (o instanceof Integer m) {
			return MARKING_NAMES[Math.max(0, Math.min(MARKING_NAMES.length - 1, m))];
		}
		String raw;
		if (o instanceof Holder<?> h && h.unwrapKey().isPresent()) {
			raw = h.unwrapKey().get().identifier().getPath();
		} else if (o instanceof StringRepresentable sr) {
			raw = sr.getSerializedName();
		} else {
			raw = o.toString().toLowerCase(java.util.Locale.ROOT);
		}
		raw = raw.replace('_', ' ');
		return raw.isEmpty() ? raw : Character.toUpperCase(raw.charAt(0)) + raw.substring(1);
	}
}
