package de.m_marvin.gcodeterminal;

import de.m_marvin.cliutil.arguments.Arguments;
import de.m_marvin.cliutil.arguments.CommandArgumentParser;
import de.m_marvin.cliutil.exception.CommandArgumentException;
import de.m_marvin.serialportaccess.SerialPort;

public class GCodeTerminal {
	
	public static void main(String[] args) {
		
		CommandArgumentParser parser = new CommandArgumentParser();
		parser.addOption("port", "\\\\.\\COM7", "serial port to G-code device");
		parser.addOption("baud", 230400, "serial port baud rate");
		
		try {
			Arguments arguments = parser.parse(args);
			System.exit(new GCodeTerminal().start(arguments));
		} catch (CommandArgumentException e) {
			System.err.println("invalid command arguments:");
			e.printStackTrace();
			System.exit(-1);
		}
		
	}
	
	private GCodeSender sender;
	private InteractiveGCodeStreamer streamer;
	
	public int start(Arguments args) throws CommandArgumentException {
		
		String portName = args.get("port");
		int portBaud = args.get("baud");
		
		SerialPort port = new SerialPort(portName);
		
		if (!port.openPort()) {
			System.err.println("unable to open port: " + portName);
			return -1;
		}
		
		port.setConfig(SerialPort.DEFAULT_PORT_CONFIGURATION);
		port.setTimeouts(0, 0);
		
		if (!port.setBaud(portBaud)) {
			System.err.println("unable to set port baud: " + portBaud);
			port.closePort();
			return -1;
		}
		
		this.sender = new GCodeSender(port.getInputStream(), port.getOutputStream());
		this.streamer = new InteractiveGCodeStreamer(this.sender, System.in, System.out);
		
		while (this.sender.isOpen())
			this.streamer.tick();
		
		port.closePort();
		return 0;
		
	}
	
}
