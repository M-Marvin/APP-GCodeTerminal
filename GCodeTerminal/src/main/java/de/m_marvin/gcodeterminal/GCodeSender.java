package de.m_marvin.gcodeterminal;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.util.ArrayDeque;
import java.util.Objects;
import java.util.Queue;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;

public class GCodeSender {
	
	private final BufferedWriter out;
	private final BufferedReader in;
	private final Thread receptor;
	private final int sendInterval; // interval in which a commands are send
	private final int maxQueueSize; // max number of commands in queue without response
	
	private boolean close; // if the sender was closed
	private boolean waiting = false; // if the sender is currently pausing transmissions on request of the device
	private Consumer<String> responseCallback; // an optional callback which receives every response string received
	private Queue<PendingCommand> commandQueue = new ArrayDeque<>(); // queue of commands currently waiting for an response
	
	private record PendingCommand(CompletableFuture<CommandResponse> future, String cmd) {}
	public static record CommandResponse(boolean success, String message) {}
	
	public static final String RESP_KEYWORD_WAIT = "wait";
	public static final String RESP_KEYWORD_ERROR = "//";
	
	@SuppressWarnings("resource")
	public GCodeSender(InputStream input, OutputStream output, int sendInterval, int maxQueueSize) {
		Objects.requireNonNull(input, "input stream must not be null");
		Objects.requireNonNull(output, "output stream must not be null");
		this.out = new BufferedWriter(new OutputStreamWriter(output));
		this.in = new BufferedReader(new InputStreamReader(input));
		if (sendInterval < 0) throw new IllegalArgumentException("sendInterval has to be >= 0");
		if (maxQueueSize <= 0) throw new IllegalArgumentException("maxQueueSize has to be > 0");
		this.sendInterval = sendInterval;
		this.maxQueueSize = maxQueueSize;
		this.receptor = new Thread(this::handleResponses, "GCodeReceptor");
		this.receptor.setDaemon(true);
		this.receptor.start();
	}
	
	public GCodeSender(InputStream input, OutputStream output) {
		this(input, output, 0, 1);
		/*
		 * NOTE on sendInterval and maxQueueSize
		 * Both allow to send multiple commands with a predefined delay between each other.
		 * This is purely experimental, and the setting 0 and 1 disable sending commands in advance entirely.
		 */
	}
	
	/**
	 * Close the sender and its input output streams.
	 * @throws IOException if the underlying IO streams throw an IOException when closing
	 */
	public void close() throws IOException {
		this.close = true;
		try {
			if (this.receptor != null)
				this.receptor.join();
		} catch (InterruptedException e) {}
		this.out.close();
		this.in.close();
	}
	
	public boolean isOpen() {
		return !this.close;
	}
	
	/**
	 * Sets an callback which is notified about every received response string from the device.
	 * @param responseCallback The callback to be called for each individual response
	 */
	public void setResponseCallback(Consumer<String> responseCallback) {
		this.responseCallback = responseCallback;
	}
	
	private void handleResponses() {
		try {
			while (!this.close) {
				String response;
				while ((response = this.in.readLine()) == null && !this.close);

				if (response.startsWith("//SD")) continue;
				
				if (this.responseCallback != null)
					this.responseCallback.accept(response);
				
				if (response.equals(RESP_KEYWORD_WAIT)) {
					this.waiting = true;
					continue;
				}
				
				synchronized (this.commandQueue) {
					this.waiting = false;
					
					var cmd = this.commandQueue.poll();
					if (cmd != null) 
						cmd.future().complete(new CommandResponse(!response.startsWith(RESP_KEYWORD_ERROR), response));
					this.commandQueue.notify();
				}
				
			}
		} catch (IOException e) {
			IOException ex = new IOException("exception while reading serial!", e);
			this.commandQueue.forEach(p -> p.future.completeExceptionally(ex));
			this.commandQueue.clear();
			try {
				close();
			} catch (IOException e1) {
				e1.printStackTrace();
			}
		}
	}
	
	/**
	 * Sends an G-Code command to the device, may block if the device is currently busy and can not receive more commands.
	 * @param command The command string to send
	 * @return An future which completes as soon as an response for the command is received
	 * @throws IOException if an IO error occurred while sending the command.
	 */
	public CompletableFuture<CommandResponse> sendGCode(String command) throws IOException {
		synchronized (this.commandQueue) {
			while (this.waiting || this.commandQueue.size() == this.maxQueueSize)
				try { this.commandQueue.wait(); } catch (InterruptedException e) {}
			
			try {
				CompletableFuture<CommandResponse> future = new CompletableFuture<>();
				this.commandQueue.add(new PendingCommand(future, command));
				
				this.out.write(command.strip());
				this.out.write("\n\r");
				this.out.flush();
				if (this.sendInterval > 0)
					try { Thread.sleep(this.sendInterval); } catch (InterruptedException e) {} // TODO
				
				return future;
			} catch (IOException e) {
				throw new IOException("unable to send command: " + command, e);
			}
		}
	}
	
	public int pendingCommands() {
		return this.commandQueue.size();
	}
	
}
