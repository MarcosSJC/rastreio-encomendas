namespace RastreioEncomendas;

/// <summary>Menu de botão direito com letra maior que o padrão do Windows (o padrão fica miúdo).</summary>
internal sealed class MenuGrande : ContextMenuStrip
{
  public MenuGrande ()
  {
    Font = new Font ("Segoe UI", 10.5f);
  }

  protected override void OnItemAdded (ToolStripItemEventArgs e)
  {
    base.OnItemAdded (e);
    // Um pouco mais de espaço entre as opções, para ficar fácil de acertar.
    if (e.Item is ToolStripMenuItem)
      e.Item.Padding = new Padding (e.Item.Padding.Left, 2, e.Item.Padding.Right, 2);
  }
}
