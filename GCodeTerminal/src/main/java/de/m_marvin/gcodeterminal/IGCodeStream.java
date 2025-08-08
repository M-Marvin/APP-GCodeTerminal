package de.m_marvin.gcodeterminal;

public interface IGCodeStream {
	
	public int totalLines();
	public int currentLine();
	public void jumpTo(int line);
	
	public String nextLine();
	public String lineAt(int line);
	
}
