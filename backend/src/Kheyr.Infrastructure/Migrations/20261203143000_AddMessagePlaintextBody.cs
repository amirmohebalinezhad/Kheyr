using Microsoft.EntityFrameworkCore.Infrastructure;
using Microsoft.EntityFrameworkCore.Migrations;

#nullable disable

namespace Kheyr.Infrastructure.Migrations
{
    /// <summary>
    /// Adds the optional plaintext body used when a user opts in to unencrypted sync so the
    /// server can score messages for spam. Encrypted-only uploads leave the column null.
    /// </summary>
    [DbContext(typeof(Data.KheyrDbContext))]
    [Migration("20261203143000_AddMessagePlaintextBody")]
    public partial class AddMessagePlaintextBody : Migration
    {
        /// <inheritdoc />
        protected override void Up(MigrationBuilder migrationBuilder)
        {
            migrationBuilder.AddColumn<string>(
                name: "PlaintextBody",
                table: "Messages",
                type: "nvarchar(max)",
                nullable: true);
        }

        /// <inheritdoc />
        protected override void Down(MigrationBuilder migrationBuilder)
        {
            migrationBuilder.DropColumn(
                name: "PlaintextBody",
                table: "Messages");
        }
    }
}
