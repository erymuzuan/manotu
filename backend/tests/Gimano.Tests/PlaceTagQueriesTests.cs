using Gimano.Core.Data;
using Microsoft.EntityFrameworkCore;

namespace Gimano.Tests;

/// <summary>
/// The tag filters must translate to SQL. No database is needed (ToQueryString doesn't connect), so this runs everywhere:
/// an untranslatable filter took reverse geocoding and nearby search down from 26 Oct to 25 Dec 2026 while every test passed.
/// </summary>
public sealed class PlaceTagQueriesTests
{
    private static string Sql(Func<IQueryable<Core.Domain.Place>, IQueryable<Core.Domain.Place>> filter)
    {
        using var ds = GimanoDb.BuildDataSource("Host=nowhere.invalid;Database=x;Username=x");
        var o = new DbContextOptionsBuilder<GimanoDbContext>();
        GimanoDb.Configure(o, ds);
        using var db = new GimanoDbContext(o.Options);
        return filter(db.Places.AsNoTracking()).ToQueryString();
    }

    [Fact]
    public void Closed_places_are_filtered_by_the_database() => Assert.Contains("manotu:closed", Sql(q => q.NotClosed()));

    [Fact]
    public void Text_in_tags_is_matched_by_the_database()
    {
        var sql = Sql(q => q.NotClosed().MatchingText("%bangi%"));
        Assert.All(new[] { "manotu:locality", "manotu:admin_names", "old_name" }, key => Assert.Contains(key, sql));
    }
}
