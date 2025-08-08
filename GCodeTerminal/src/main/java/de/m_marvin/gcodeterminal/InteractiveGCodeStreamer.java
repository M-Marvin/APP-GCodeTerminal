package de.m_marvin.gcodeterminal;

import java.io.BufferedWriter;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.io.OutputStreamWriter;

import de.m_marvin.cliutil.CommandLineReader;
import de.m_marvin.cliutil.commands.CommandContext;
import de.m_marvin.cliutil.commands.Commands;
import de.m_marvin.cliutil.commands.arguments.BooleanArgument;
import de.m_marvin.cliutil.commands.arguments.IntegerArgument;
import de.m_marvin.cliutil.commands.arguments.StringArgument;
import de.m_marvin.cliutil.commands.node.RootCommandNode;
import de.m_marvin.cliutil.exception.CommandException;
import de.m_marvin.gcodeterminal.GCodeSender.CommandResponse;

public class InteractiveGCodeStreamer {
	
	private final GCodeSender sender;
	private final BufferedWriter consoleOut;
	private final CommandLineReader consoleIn;
	private final RootCommandNode<CommandContext> commandRoot;
	
	private IGCodeStream stream;
	private boolean isHold = true;
	private boolean echoSerial = true;
	
	public InteractiveGCodeStreamer(GCodeSender sender, InputStream consoleIn, OutputStream consoleOut) {
		this.sender = sender;
		this.consoleIn = new CommandLineReader(consoleIn);
		this.consoleOut = new BufferedWriter(new OutputStreamWriter(consoleOut));
		this.commandRoot = new RootCommandNode<>();
		setupCommands();
	}
	
	public void setStream(IGCodeStream stream) {
		if (isStreaming())
			throw new IllegalStateException("gcode stream is currently active!");
		this.stream = stream;
		reset();
	}
	
	public void close() {
		halt();
		try {
			this.sender.close();
		} catch (IOException e) {}
	}
	
	public void resume() {
		if (this.stream == null) return;
		print("[i] resume at: [%d]", sendLines());
		this.isHold = false;
	}
	
	public void halt() {
		this.isHold = true;
		if (this.stream == null) return;
		print("[i] halted at: [%d]", sendLines());
	}
	
	public void reset() {
		this.isHold = true;
		if (this.stream == null) return;
		this.stream.jumpTo(0);
		print("[i] reset to start of file: [0]");
	}
	
	public boolean isStreaming() {
		return !this.isHold;
	}
	
	public void jumpTo(int line) {
		if (this.stream == null) return;
		this.stream.jumpTo(line);
		print("[i] jumped to line: [%d]", line);
	}
	
	public void setEchoSerial(boolean echoSerial) {
		this.echoSerial = echoSerial;
	}
	
	public int totalLines() {
		if (this.stream == null) return 0;
		return this.stream.totalLines();
	}
	
	public int sendLines() {
		if (this.stream == null) return 0;
		return this.stream.currentLine();
	}
	
	public int pendingLines() {
		return this.sender.pendingCommands();
	}
	
	private void print(String msg, Object... args) {
		try {
			this.consoleOut.write(String.format(msg, args));
			this.consoleOut.write("\n");
			this.consoleOut.flush();
		} catch (IOException e) {}
	}
	
	private void processResponse(CommandResponse response) {
		if (this.echoSerial)
			print("[<] " + response.message() + "\n");
		if (!response.success() && isStreaming()) {
			print("[!] command failed, streaming halted at: [%d]", sendLines());
			halt();
		}
	}

	public void send(String gcode) {
		try {
			this.sender.sendGCode(gcode).thenAccept(this::processUserResponse);
		} catch (IOException e) {
			print("[!] sending comand failed: " + gcode);
		}
	}
	
	private void processUserResponse(CommandResponse response) {
		print("[<] " + response.message() + "\n");
	}
	
	public void tick() {
		
		String cmdline = null;
		if (!isStreaming())
			cmdline = this.consoleIn.waitForLine();
		else
			cmdline = this.consoleIn.readLine().orElse(null);
		if (cmdline != null)
			processUserCommand(cmdline);
		
		if (isStreaming()) {
			
			String line = this.stream.nextLine();
			if (line == null) {
				halt();
			} else {
				try {
					if (this.echoSerial)
						print("[>] " + line);
					this.sender.sendGCode(line).thenAccept(this::processResponse);//.join(); // TODO
				} catch (IOException e) {
					print("[!] sending comand failed, streaming halted at: [%d] %s", sendLines(), line);
					halt();
					this.stream.jumpTo(this.stream.currentLine() - 1);
				}
			}
			
		}
		
	}
	
	public boolean loadFile(File file) {
		
		if (!file.isFile()) {
			print("[!] file not found: " + file);
			return false;
		}
		
		try {
			setStream(new BufferedGCodeStream(new InputStreamReader(new FileInputStream(file))));
			return true;
		} catch (IOException e) {
			print("[!] exception while loading file!");
			e.printStackTrace();
			return false;
		}
		
	}
	
	public void printGCode() {
		if (this.stream == null) return;
		for (int i = 0; i < this.stream.totalLines(); i++) {
			print("[%d]\t%s", i, this.stream.lineAt(i));
		}
	}
	
	private void setupCommands() {
		this.commandRoot
			.then(	Commands.literal("exit")	.execute(ctx -> { close(); return true; })		)
			.then(	Commands.literal("send")	.execute(ctx -> { resume(); return true; })		)
			.then(	Commands.literal("resume")	.execute(ctx -> { resume(); return true; })		)
			.then(	Commands.literal("halt")	.execute(ctx -> { halt(); return true; })		)
			.then(	Commands.literal("reset")	.execute(ctx -> { reset(); return true; })		)
			.then(	
					Commands.literal("jump")
					.then(
						Commands.argument("line", new IntegerArgument(10, 0, Integer.MAX_VALUE))
						.execute(ctx -> { jumpTo(ctx.getArgument("line", Integer.class)); return true; })
					)
			)
			.then(	
					Commands.literal("echo")
					.then(
							Commands.argument("doecho", new BooleanArgument())
							.execute(ctx -> { setEchoSerial(ctx.getArgument("doecho", Boolean.class)); return true; })
					)
			)
			.then(
					Commands.literal("load")
					.then(
							Commands.argument("file", new StringArgument(null))
							.execute(ctx -> loadFile(new File(ctx.getArgument("file", String.class))))
					)
			)
			.then(	Commands.literal("print")	.execute(ctx -> { printGCode(); return true; })	);
	}
	
	public void processUserCommand(String cmdline) {
		if (cmdline.isBlank()) return;
		
		if (Character.isUpperCase(cmdline.charAt(0))) {
			send(cmdline);
		} else {

			try {
				if (!this.commandRoot.parse(new CommandContext(), cmdline)) {
					print("[!] user command failed to execute: " + cmdline);
				}
			} catch (Exception e) {
				print("[!] exception in user command: " + e.getMessage());
				while (e.getCause() instanceof CommandException ce) {
					print("[!]\t" + ce.getMessage());
					e = ce;
				}
			}
			
		}
		
	}
	
}
