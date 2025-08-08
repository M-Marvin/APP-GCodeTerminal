package de.m_marvin.gcodeterminal;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.Reader;
import java.util.ArrayList;
import java.util.List;

public class BufferedGCodeStream implements IGCodeStream {
	
	private List<String> gcode = new ArrayList<>();
	private int current = 0;
	
	public BufferedGCodeStream(Reader reader) throws IOException {
		BufferedReader lineReader = new BufferedReader(reader);
		String line;
		while ((line = lineReader.readLine()) != null) {
			gcode.add(line);
		}
		lineReader.close();
	}
	
	@Override
	public int totalLines() {
		return this.gcode.size();
	}

	@Override
	public int currentLine() {
		return this.current;
	}

	@Override
	public void jumpTo(int line) {
		if (line < 0 || line >= totalLines())
			throw new IndexOutOfBoundsException("line index out of bounds: " + line);
		this.current = line;
	}

	@Override
	public String nextLine() {
		String line;
		do {
			if (this.current >= totalLines()) return null;
			this.current++;
			line = this.gcode.get(this.current - 1).strip();
		} while (line.isBlank() || line.startsWith(";"));
		return line;
	}

	@Override
	public String lineAt(int line) {
		if (line < 0 || line >= totalLines())
			throw new IndexOutOfBoundsException("line index out of bounds: " + line);
		return this.gcode.get(line);
	}

}
