package portcraft.server;

import java.util.List;

/**
 * Comment lancer un serveur, depuis son dossier.
 *
 * @param jvm options de Java que le dossier impose, par exemple {@code @user_jvm_args.txt}
 * @param program ce que Java doit lancer, par exemple {@code -jar paper.jar} ou {@code @libraries/…/win_args.txt}
 */
public record Launch(List<String> jvm, List<String> program) {
	public Launch {
		jvm = List.copyOf(jvm);
		program = List.copyOf(program);
	}

	public static Launch jar(String name) {
		return new Launch(List.of(), List.of("-jar", name));
	}
}
