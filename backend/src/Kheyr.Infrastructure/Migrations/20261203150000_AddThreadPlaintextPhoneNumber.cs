using Microsoft.EntityFrameworkCore.Infrastructure;
using Microsoft.EntityFrameworkCore.Migrations;

#nullable disable

namespace Kheyr.Infrastructure.Migrations
{
    /// <summary>
    /// Stores the raw counterpart number for users who opted in to unencrypted sync, so a spam
    /// sender can be flagged by number. Encrypted-only uploads leave it null.
    /// </summary>
    [DbContext(typeof(Data.KheyrDbContext))]
    [Migration("20261203150000_AddThreadPlaintextPhoneNumber")]
    public partial class AddThreadPlaintextPhoneNumber : Migration
    {
        /// <inheritdoc />
        protected override void Up(MigrationBuilder migrationBuilder)
        {
            migrationBuilder.AddColumn<string>(
                name: "PlaintextPhoneNumber",
                table: "Threads",
                type: "nvarchar(max)",
                nullable: true);
        }

        /// <inheritdoc />
        protected override void Down(MigrationBuilder migrationBuilder)
        {
            migrationBuilder.DropColumn(
                name: "PlaintextPhoneNumber",
                table: "Threads");
        }
    }
}
